package com.weave.estimate.calc;

import com.weave.estimate.dto.CalculationDtos.CalendarInput;
import com.weave.estimate.dto.CalculationDtos.LineInput;
import com.weave.estimate.dto.CalculationDtos.ScheduleLine;
import com.weave.estimate.dto.CalculationDtos.ScheduleRequest;
import com.weave.estimate.dto.CalculationDtos.ScheduleResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 계산식 v1 일정 중 37번(소요 영업일)과 42번(남은 영업일)만 계산한다.
 *
 * <p>시작 가능일·예상 완료일·일정 영향(38~41)은 담당자 배정, 선행 관계, 계획 완료일 데이터가 없어
 * 계산하지 않고 null과 사유를 돌려준다. 소요 영업일 = ceil(작업 시간 / 일별 유효 투입 시간)이며
 * 일별 유효 투입 시간 설정이 없으면 1MD 시간(전일 투입 1인)을 가정하고 assumedFullTime으로 표시한다.
 * 남은 영업일은 기준일 다음 날부터 종료일까지(종료일 포함)의 근무일 수다.
 */
public final class BusinessDayCalculator {

    public static final String UNAVAILABLE_REASON =
            "담당자 배정·선행 관계·계획 완료일 정보가 없어 시작일·완료일·일정 영향은 산정하지 않음";
    private static final BigDecimal MAX_HOURS = BigDecimal.valueOf(24);

    private BusinessDayCalculator() {
    }

    public static ScheduleResult calculate(ScheduleRequest request) {
        if (request == null || request.lines() == null) throw invalid("schedule request requires lines");
        BigDecimal hoursPerMd = request.hoursPerMd() == null ? BigDecimal.valueOf(8) : request.hoursPerMd();
        requireHours(hoursPerMd, "hours_per_md");
        CalendarInput calendar = request.calendar();
        BigDecimal configured = calendar == null ? null : calendar.dailyEffectiveHours();
        BigDecimal daily = configured == null ? hoursPerMd : configured;
        requireHours(daily, "daily_effective_hours");
        Set<Integer> workdays = new HashSet<>(calendar == null || calendar.workdays() == null
                || calendar.workdays().isEmpty() ? List.of(1, 2, 3, 4, 5) : calendar.workdays());
        if (workdays.stream().anyMatch(day -> day == null || day < 1 || day > 7)) {
            throw invalid("workdays must be ISO weekdays 1..7");
        }
        Set<LocalDate> holidays = new HashSet<>();
        if (calendar != null && calendar.holidays() != null) {
            for (String holiday : calendar.holidays()) holidays.add(day(holiday, "holiday"));
        }

        List<ScheduleLine> lines = new ArrayList<>();
        Map<String, Integer> byRole = new LinkedHashMap<>();
        int position = 0;
        for (LineInput line : request.lines()) {
            position++;
            if (line == null || line.role() == null || line.md() == null) throw invalid("lines require role and md");
            if (line.md().signum() < 0) throw invalid("md must be >= 0");
            BigDecimal hours = line.md().multiply(hoursPerMd);
            int days = hours.divide(daily, 0, RoundingMode.CEILING).intValueExact();
            byRole.merge(line.role(), days, Integer::sum);
            lines.add(new ScheduleLine(line.key() == null || line.key().isBlank() ? "L" + position : line.key(),
                    line.role(), PricingCalculator.num(hours), days));
        }

        Integer remaining = null;
        String basis = null;
        if (request.endDate() != null && !request.endDate().isBlank() && request.asOf() != null
                && !request.asOf().isBlank()) {
            basis = request.endBasis() == null ? "contract_end" : request.endBasis();
            if (!basis.equals("planned_end") && !basis.equals("contract_end")) {
                throw invalid("unknown end_basis " + basis);
            }
            remaining = businessDaysBetween(day(request.asOf(), "as_of"), day(request.endDate(), "end_date"),
                    workdays, holidays);
        }
        return new ScheduleResult(List.copyOf(lines), byRole, PricingCalculator.num(daily), configured == null,
                !holidays.isEmpty(), trimDate(request.asOf()), trimDate(request.endDate()), remaining,
                remaining == null ? null : basis, null, null, null, UNAVAILABLE_REASON);
    }

    /** start 다음 날부터 end까지(포함)의 근무일 수. end가 start 이전이면 0. */
    public static int businessDaysBetween(LocalDate start, LocalDate end, Set<Integer> workdays,
                                          Set<LocalDate> holidays) {
        int count = 0;
        for (LocalDate day = start.plusDays(1); !day.isAfter(end); day = day.plusDays(1)) {
            if (workdays.contains(day.getDayOfWeek().getValue()) && !holidays.contains(day)) count++;
        }
        return count;
    }

    private static void requireHours(BigDecimal value, String name) {
        if (value.signum() <= 0 || value.compareTo(MAX_HOURS) > 0) throw invalid(name + " must be within (0, 24]");
    }

    private static String trimDate(String value) {
        return value == null || value.isBlank() ? null : value.substring(0, Math.min(10, value.length()));
    }

    private static LocalDate day(String value, String name) {
        try {
            return LocalDate.parse(value.substring(0, Math.min(10, value.length())));
        } catch (DateTimeParseException | NullPointerException e) {
            throw invalid(name + " must be an ISO date");
        }
    }

    private static CalculationInputException invalid(String message) {
        return new CalculationInputException(message);
    }
}
