package com.weave.estimate.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 일정 계산기(schedule-v1) 입출력. 계산식 v1의 38~41번(선행 조건, 시작 가능일, 예상 완료일, 일정 영향)을 다룬다.
 * 입력은 승인된 일정·공수 엑셀(기존 작업·담당자·근무일)과 Agent 3가 제안한 변경 작업이다.
 * 날짜는 ISO(YYYY-MM-DD), 시간 단위는 h, 요일은 ISO(월=1 ~ 일=7).
 */
public final class ScheduleDtos {

    private ScheduleDtos() {
    }

    /** dailyHours: 기존 업무·휴가를 뺀, 이 프로젝트에 쓸 수 있는 하루 시간. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PersonInput(String id, BigDecimal dailyHours, String availableFrom) {
    }

    /** person=null이면 전체(회사 휴무 등). hours=0이면 해당 날짜 근무 없음, 양수면 그 날의 근무 가능 시간. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExceptionInput(String person, String date, BigDecimal hours) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaskInput(String id, String person, BigDecimal hours, List<String> predecessors) {
    }

    /** 변경으로 새로 생기는 작업. successors에 적힌 기존 작업은 이 작업이 끝난 뒤에 시작한다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AddedTaskInput(String id, String person, BigDecimal hours, List<String> predecessors,
                                 List<String> successors) {
    }

    /** 기존 작업의 남은 시간이 늘어나는 경우(재작업·추가 테스트 등). */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtendedTaskInput(String taskId, BigDecimal hours) {
    }

    /** changeHours: 변경으로 늘어나는 총 시간. 산정 금액의 총 시간과 같아야 한다(다르면 거부). */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChangeInput(List<AddedTaskInput> added, List<ExtendedTaskInput> extended, BigDecimal changeHours) {
    }

    /**
     * startDate: 일정 계산 시작일. plannedEnd: 현재 유효한 계획 완료일(없으면 일정 영향은 null).
     * workdays: 근무 요일. exceptions: 휴무·예외 근무일.
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ScheduleCalculationRequest(String startDate, String plannedEnd, List<Integer> workdays,
                                             List<ExceptionInput> exceptions, List<PersonInput> people,
                                             List<TaskInput> baselineTasks, ChangeInput change) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Allocation(String taskId, String date, String hours) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record TaskPlan(String id, String person, String hours, List<String> predecessors, String start,
                           String end) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Plan(String end, List<TaskPlan> tasks, List<Allocation> allocations) {
    }

    /**
     * impactBusinessDays(41번): plannedEnd 다음 날부터 변경 후 완료일까지의 영업일. 계획 완료일이 없으면 null.
     * impactVsBaselineBusinessDays: 같은 엑셀로 계산한 기존 완료일 대비 늘어난 영업일(계획 완료일과 무관한 참고값).
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ScheduleCalculationResult(
            String formulaVersion, String startDate, String plannedEnd, Plan baseline, Plan changed,
            String changeStartDate, String estimatedEndDate, Integer impactBusinessDays,
            int impactVsBaselineBusinessDays, String changeHours, List<String> assumptions,
            Map<String, Object> snapshot) {
    }
}
