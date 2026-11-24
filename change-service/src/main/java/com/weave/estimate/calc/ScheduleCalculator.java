package com.weave.estimate.calc;

import com.weave.estimate.dto.ScheduleDtos.AddedTaskInput;
import com.weave.estimate.dto.ScheduleDtos.Allocation;
import com.weave.estimate.dto.ScheduleDtos.ExceptionInput;
import com.weave.estimate.dto.ScheduleDtos.ExtendedTaskInput;
import com.weave.estimate.dto.ScheduleDtos.PersonInput;
import com.weave.estimate.dto.ScheduleDtos.Plan;
import com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationRequest;
import com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult;
import com.weave.estimate.dto.ScheduleDtos.TaskInput;
import com.weave.estimate.dto.ScheduleDtos.TaskPlan;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 일정 계산기(schedule-v1). 계산식 v1의 38~41번을 계산하는 순수 함수다.
 *
 * <p>규칙
 * <ul>
 *   <li>선행 조건: 선행 작업이 모두 끝난 날의 <b>다음 근무일</b>부터 시작한다(당일 이어받기·분할 병렬화 없음).</li>
 *   <li>배정: 작업별 남은 시간을 담당자의 하루 가용 시간 안에서 날짜 순으로 채운다. 같은 담당자의 같은 날 시간은
 *       여러 작업이 나눠 쓰며 초과 배정하지 않는다. 인원을 늘려도 기간을 비례로 줄이지 않는다.</li>
 *   <li>처리 순서: 선행 관계를 지키는 범위에서 입력 순서(기존 작업 → 새 작업)를 따른다.</li>
 *   <li>근무일: 근무 요일이면서 전체 휴무가 아닌 날. 예외 근무일은 그 날 그 사람(또는 전체)의 시간을 덮어쓴다.</li>
 *   <li>일정 영향: 계획 완료일 다음 날부터 변경 후 완료일까지의 영업일. 일찍 끝나면 0. 계획 완료일이 없으면 null.</li>
 * </ul>
 * 같은 엑셀로 기존 계획과 변경 후 계획을 모두 계산하므로, 엑셀이 실제와 다르면 결과도 다르다. 결과는 가정값이다.
 */
public final class ScheduleCalculator {

    public static final String FORMULA_VERSION = "schedule-v1";
    private static final int MAX_DAYS = 1100;
    private static final int MAX_TASKS = 400;
    private static final BigDecimal MAX_HOURS = BigDecimal.valueOf(24);

    private ScheduleCalculator() {
    }

    public static ScheduleCalculationResult calculate(ScheduleCalculationRequest request) {
        if (request == null) throw invalid("일정 계산 입력이 필요합니다.");
        LocalDate start = date(request.startDate(), "start_date", true);
        LocalDate plannedEnd = date(request.plannedEnd(), "planned_end", false);
        Set<Integer> workdays = workdays(request.workdays());
        Map<String, PersonInput> people = people(request.people(), start);
        Map<String, Map<LocalDate, BigDecimal>> personExceptions = new HashMap<>();
        Map<LocalDate, BigDecimal> globalExceptions = new HashMap<>();
        exceptions(request.exceptions(), people, personExceptions, globalExceptions);
        Calendar calendar = new Calendar(workdays, people, personExceptions, globalExceptions);

        List<Task> baseline = baselineTasks(request.baselineTasks(), people);
        List<Task> changed = changedTasks(baseline, request.change(), people);
        BigDecimal changeHours = sum(changed).subtract(sum(baseline));
        if (request.change() != null && request.change().changeHours() != null
                && changeHours.compareTo(request.change().changeHours()) != 0) {
            throw invalid("변경 작업 시간 합계(" + plain(changeHours) + "h)가 산정 시간("
                    + plain(request.change().changeHours()) + "h)과 다릅니다.");
        }

        Plan before = schedule(baseline, start, calendar);
        Plan after = schedule(changed, start, calendar);
        LocalDate baselineEnd = date(before.end(), "baseline_end", false);
        LocalDate changedEnd = date(after.end(), "changed_end", false);

        Set<String> changedIds = new LinkedHashSet<>();
        if (request.change() != null) {
            if (request.change().added() != null) request.change().added().forEach(t -> changedIds.add(t.id()));
            if (request.change().extended() != null) request.change().extended().forEach(t -> changedIds.add(t.taskId()));
        }
        String changeStart = after.tasks().stream().filter(t -> changedIds.contains(t.id()) && t.start() != null)
                .map(TaskPlan::start).min(String::compareTo).orElse(null);

        Integer impact = plannedEnd == null || changedEnd == null ? null
                : calendar.businessDaysBetween(plannedEnd, changedEnd);
        int vsBaseline = baselineEnd == null || changedEnd == null ? 0
                : calendar.businessDaysBetween(baselineEnd, changedEnd);

        List<String> assumptions = new ArrayList<>(List.of(
                "선행 작업 종료 다음 근무일 착수(당일 이어받기·분할 병렬화 없음)",
                "담당자 하루 가용 시간은 기존 업무·휴가를 뺀 값으로 입력된 것으로 본다",
                "같은 담당자의 작업은 입력 순서대로 시간을 나눠 쓴다"));
        if (plannedEnd == null) assumptions.add("현재 계획 완료일이 없어 일정 영향(41번)은 계산하지 않음");
        return new ScheduleCalculationResult(FORMULA_VERSION, start.toString(),
                plannedEnd == null ? null : plannedEnd.toString(), before, after, changeStart, after.end(), impact,
                vsBaseline, plain(changeHours), List.copyOf(assumptions), null);
    }

    // ---------------------------------------------------------------- scheduling

    private static Plan schedule(List<Task> tasks, LocalDate start, Calendar calendar) {
        Map<String, LocalDate> finish = new HashMap<>();
        Map<String, LocalDate> begin = new HashMap<>();
        Map<String, BigDecimal> used = new HashMap<>();
        List<Allocation> allocations = new ArrayList<>();
        Set<String> done = new LinkedHashSet<>();
        while (done.size() < tasks.size()) {
            Task next = null;
            for (Task task : tasks) {
                if (!done.contains(task.id) && done.containsAll(task.predecessors)) {
                    next = task;
                    break;
                }
            }
            if (next == null) throw invalid("선행 작업이 순환합니다.");
            LocalDate earliest = max(start, calendar.availableFrom(next.person));
            for (String p : next.predecessors) {
                if (finish.get(p) != null) earliest = max(earliest, finish.get(p).plusDays(1));
            }
            BigDecimal remaining = next.hours;
            LocalDate day = earliest;
            LocalDate first = null, last = null;
            int guard = 0;
            while (remaining.signum() > 0) {
                if (++guard > MAX_DAYS) {
                    throw invalid(next.id + ": " + MAX_DAYS + "일 안에 배정할 수 없습니다. 담당자 가용 시간을 확인해주세요.");
                }
                String key = next.person + "|" + day;
                BigDecimal free = calendar.capacity(next.person, day).subtract(used.getOrDefault(key, BigDecimal.ZERO));
                if (free.signum() > 0) {
                    BigDecimal take = free.min(remaining);
                    used.merge(key, take, BigDecimal::add);
                    remaining = remaining.subtract(take);
                    allocations.add(new Allocation(next.id, day.toString(), plain(take)));
                    if (first == null) first = day;
                    last = day;
                }
                day = day.plusDays(1);
            }
            if (last == null) {
                // 0시간 작업: 기간을 차지하지 않고 선행 작업이 끝난 시점에 끝난 것으로 본다.
                for (String p : next.predecessors) if (finish.get(p) != null) last = max(last, finish.get(p));
            }
            begin.put(next.id, first);
            finish.put(next.id, last);
            done.add(next.id);
        }
        List<TaskPlan> plans = new ArrayList<>();
        LocalDate end = null;
        for (Task task : tasks) {
            LocalDate f = finish.get(task.id);
            end = max(end, f);
            LocalDate b = begin.get(task.id);
            plans.add(new TaskPlan(task.id, task.person, plain(task.hours), List.copyOf(task.predecessors),
                    b == null ? null : b.toString(), f == null ? null : f.toString()));
        }
        // 배정 목록은 처리(착수 가능) 순서, 같은 작업 안에서는 날짜 순이다.
        List<String> sequence = new ArrayList<>(done);
        allocations.sort((a, b) -> {
            int byTask = Integer.compare(sequence.indexOf(a.taskId()), sequence.indexOf(b.taskId()));
            return byTask != 0 ? byTask : a.date().compareTo(b.date());
        });
        return new Plan(end == null ? null : end.toString(), List.copyOf(plans), List.copyOf(allocations));
    }

    // ---------------------------------------------------------------- inputs

    private static List<Task> baselineTasks(List<TaskInput> input, Map<String, PersonInput> people) {
        if (input == null || input.isEmpty()) throw invalid("기존 작업이 필요합니다.");
        if (input.size() > MAX_TASKS) throw invalid("작업은 " + MAX_TASKS + "개까지 지원합니다.");
        List<Task> tasks = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (TaskInput t : input) {
            if (t == null || blank(t.id())) throw invalid("작업 ID가 필요합니다.");
            if (!ids.add(t.id())) throw invalid("작업 ID가 중복되었습니다: " + t.id());
            tasks.add(new Task(t.id(), person(t.person(), people, t.id()), hours(t.hours(), t.id()),
                    new ArrayList<>(t.predecessors() == null ? List.of() : t.predecessors())));
        }
        checkPredecessors(tasks);
        return tasks;
    }

    private static List<Task> changedTasks(List<Task> baseline, com.weave.estimate.dto.ScheduleDtos.ChangeInput change,
                                           Map<String, PersonInput> people) {
        Map<String, Task> byId = new LinkedHashMap<>();
        baseline.forEach(t -> byId.put(t.id, t.copy()));
        if (change == null) return new ArrayList<>(byId.values());
        if (change.extended() != null) {
            for (ExtendedTaskInput e : change.extended()) {
                if (e == null || !byId.containsKey(e.taskId())) {
                    throw invalid("늘어나는 기존 작업을 찾을 수 없습니다: " + (e == null ? null : e.taskId()));
                }
                Task t = byId.get(e.taskId());
                t.hours = t.hours.add(hours(e.hours(), e.taskId()));
            }
        }
        if (change.added() != null) {
            for (AddedTaskInput a : change.added()) {
                if (a == null || blank(a.id())) throw invalid("새 작업 ID가 필요합니다.");
                if (byId.containsKey(a.id())) throw invalid("새 작업 ID가 기존 작업과 겹칩니다: " + a.id());
                byId.put(a.id(), new Task(a.id(), person(a.person(), people, a.id()), hours(a.hours(), a.id()),
                        new ArrayList<>(a.predecessors() == null ? List.of() : a.predecessors())));
            }
            for (AddedTaskInput a : change.added()) {
                for (String successor : a.successors() == null ? List.<String>of() : a.successors()) {
                    Task s = byId.get(successor);
                    if (s == null) throw invalid(a.id() + ": 후속 작업을 찾을 수 없습니다: " + successor);
                    if (!s.predecessors.contains(a.id())) s.predecessors.add(a.id());
                }
            }
        }
        List<Task> tasks = new ArrayList<>(byId.values());
        if (tasks.size() > MAX_TASKS) throw invalid("작업은 " + MAX_TASKS + "개까지 지원합니다.");
        checkPredecessors(tasks);
        return tasks;
    }

    private static void checkPredecessors(List<Task> tasks) {
        Set<String> ids = new HashSet<>();
        tasks.forEach(t -> ids.add(t.id));
        for (Task t : tasks) {
            for (String p : t.predecessors) {
                if (!ids.contains(p)) throw invalid(t.id + ": 선행 작업을 찾을 수 없습니다: " + p);
                if (p.equals(t.id)) throw invalid(t.id + ": 자기 자신을 선행 작업으로 지정할 수 없습니다.");
            }
        }
    }

    private static Map<String, PersonInput> people(List<PersonInput> input, LocalDate start) {
        if (input == null || input.isEmpty()) throw invalid("담당자가 필요합니다.");
        Map<String, PersonInput> people = new LinkedHashMap<>();
        for (PersonInput p : input) {
            if (p == null || blank(p.id())) throw invalid("담당자 ID가 필요합니다.");
            if (p.dailyHours() == null || p.dailyHours().signum() < 0 || p.dailyHours().compareTo(MAX_HOURS) > 0) {
                throw invalid(p.id() + ": 하루 가용 시간은 0~24시간이어야 합니다.");
            }
            date(p.availableFrom(), "available_from", false);
            if (people.put(p.id(), p) != null) throw invalid("담당자가 중복되었습니다: " + p.id());
        }
        return people;
    }

    private static void exceptions(List<ExceptionInput> input, Map<String, PersonInput> people,
                                   Map<String, Map<LocalDate, BigDecimal>> perPerson,
                                   Map<LocalDate, BigDecimal> global) {
        if (input == null) return;
        for (ExceptionInput e : input) {
            if (e == null) throw invalid("예외 근무일 형식이 올바르지 않습니다.");
            LocalDate day = date(e.date(), "exception date", true);
            if (e.hours() == null || e.hours().signum() < 0 || e.hours().compareTo(MAX_HOURS) > 0) {
                throw invalid(day + ": 예외 근무 시간은 0~24시간이어야 합니다.");
            }
            if (e.person() == null) {
                if (global.put(day, e.hours()) != null) throw invalid(day + ": 전체 예외 근무일이 중복되었습니다.");
            } else {
                if (!people.containsKey(e.person())) throw invalid("예외 근무일의 담당자를 찾을 수 없습니다: " + e.person());
                if (perPerson.computeIfAbsent(e.person(), k -> new HashMap<>()).put(day, e.hours()) != null) {
                    throw invalid(day + ": " + e.person() + "의 예외 근무일이 중복되었습니다.");
                }
            }
        }
    }

    private static Set<Integer> workdays(List<Integer> input) {
        List<Integer> days = input == null || input.isEmpty() ? List.of(1, 2, 3, 4, 5) : input;
        if (days.stream().anyMatch(d -> d == null || d < 1 || d > 7)) throw invalid("근무 요일은 1(월)~7(일)이어야 합니다.");
        return new HashSet<>(days);
    }

    private static String person(String id, Map<String, PersonInput> people, String task) {
        if (blank(id)) throw invalid(task + ": 담당자가 필요합니다.");
        if (!people.containsKey(id)) throw invalid(task + ": 담당자를 찾을 수 없습니다: " + id);
        return id;
    }

    private static BigDecimal hours(BigDecimal value, String task) {
        if (value == null || value.signum() < 0) throw invalid(task + ": 시간은 0 이상이어야 합니다.");
        return value;
    }

    private static BigDecimal sum(List<Task> tasks) {
        return tasks.stream().map(t -> t.hours).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static LocalDate date(String value, String name, boolean required) {
        if (blank(value)) {
            if (required) throw invalid(name + "가 필요합니다.");
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, Math.min(10, value.length())));
        } catch (DateTimeParseException e) {
            throw invalid(name + "는 YYYY-MM-DD 형식이어야 합니다: " + value);
        }
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String plain(BigDecimal value) {
        return PricingCalculator.num(value);
    }

    private static CalculationInputException invalid(String message) {
        return new CalculationInputException(message);
    }

    // ---------------------------------------------------------------- helpers

    private static final class Task {
        private final String id;
        private final String person;
        private BigDecimal hours;
        private final List<String> predecessors;

        private Task(String id, String person, BigDecimal hours, List<String> predecessors) {
            this.id = id;
            this.person = person;
            this.hours = hours;
            this.predecessors = predecessors;
        }

        private Task copy() {
            return new Task(id, person, hours, new ArrayList<>(predecessors));
        }
    }

    private record Calendar(Set<Integer> workdays, Map<String, PersonInput> people,
                            Map<String, Map<LocalDate, BigDecimal>> personExceptions,
                            Map<LocalDate, BigDecimal> globalExceptions) {

        LocalDate availableFrom(String person) {
            String from = people.get(person).availableFrom();
            return from == null || from.isBlank() ? null : LocalDate.parse(from.substring(0, 10));
        }

        BigDecimal capacity(String person, LocalDate day) {
            LocalDate from = availableFrom(person);
            if (from != null && day.isBefore(from)) return BigDecimal.ZERO;
            BigDecimal own = personExceptions.getOrDefault(person, Map.of()).get(day);
            if (own != null) return own;
            BigDecimal all = globalExceptions.get(day);
            if (all != null) return all.min(people.get(person).dailyHours());
            return workdays.contains(day.getDayOfWeek().getValue()) ? people.get(person).dailyHours() : BigDecimal.ZERO;
        }

        boolean businessDay(LocalDate day) {
            BigDecimal all = globalExceptions.get(day);
            if (all != null) return all.signum() > 0;
            return workdays.contains(day.getDayOfWeek().getValue());
        }

        /** from 다음 날부터 to까지(포함)의 영업일. to가 from 이전이면 0. */
        int businessDaysBetween(LocalDate from, LocalDate to) {
            int count = 0;
            for (LocalDate d = from.plusDays(1); !d.isAfter(to); d = d.plusDays(1)) if (businessDay(d)) count++;
            return count;
        }
    }
}
