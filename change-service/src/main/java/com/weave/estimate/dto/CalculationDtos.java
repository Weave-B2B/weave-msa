package com.weave.estimate.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 계산식 v1(calc-v1) 입출력. 공식은 Backend에서만 실행하며 AI는 snake_case API를 사용한다.
 * 금액은 KRW·VAT 별도, 비율은 0.3 형태(백분율 아님).
 */
public final class CalculationDtos {

    public record PricingEdit(@jakarta.validation.constraints.NotBlank String expectedInputHash,
                              @jakarta.validation.constraints.NotNull AdjustmentsInput adjustments,
                              @jakarta.validation.constraints.NotBlank String reason) {}

    /** PM 금액 확정: 합성 정책 금액임을 확인한다. */
    public record PricingConfirm(@jakarta.validation.constraints.NotBlank String expectedInputHash,
                                 boolean acknowledgeSyntheticPolicy) {}

    private CalculationDtos() {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RateInput(BigDecimal cost, BigDecimal price) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RateCardInput(String id, BigDecimal hoursPerMd, Map<String, RateInput> rates) {
    }

    /** sellRate·costRate가 있으면 단가표 대신 그 값(저장된 단가 스냅샷)을 쓴다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LineInput(String key, String role, BigDecimal md, BigDecimal sellRate, BigDecimal costRate, Boolean billable,
                            @JsonAlias("roleRateId") @JsonInclude(JsonInclude.Include.NON_NULL) String roleRateId) {
        public LineInput(String key, String role, BigDecimal md, BigDecimal sellRate, BigDecimal costRate, Boolean billable) {
            this(key, role, md, sellRate, costRate, billable, null);
        }

        public LineInput(String key, String role, BigDecimal md, BigDecimal sellRate, BigDecimal costRate) {
            this(key, role, md, sellRate, costRate, null);
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExpenseInput(String name, BigDecimal internalCost, Boolean billable, BigDecimal billableAmount,
                               BigDecimal markupRatio, BigDecimal markupAmount) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SeparateItemInput(String name, BigDecimal amount, BigDecimal cost) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DiscountInput(BigDecimal amount, BigDecimal ratio) {
    }

    /** expensesState: NOT_ENTERED(미입력) · CONFIRMED_NONE(없음 확인) · ENTERED */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AdjustmentsInput(String expensesState, List<ExpenseInput> expenses,
                                   List<SeparateItemInput> separateItems, DiscountInput discount, BigDecimal surchargeRatio, String vatMode) {
        public AdjustmentsInput(String state, List<ExpenseInput> expenses, List<SeparateItemInput> items, DiscountInput discount) {
            this(state, expenses, items, discount, null, null);
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VatPolicy(Boolean taxable, BigDecimal ratio, String rounding) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContingencyPolicy(BigDecimal ratio, String base) {
    }

    /** status: SYNTHETIC · UNCONFIRMED · CONFIRMED. CONFIRMED가 아니면 결과는 잠정이다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PolicyInput(String status, BigDecimal hoursPerMd, VatPolicy vat, ContingencyPolicy contingency) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PreviousInput(BigDecimal totalMd, BigDecimal supplyAmount) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PricingRequest(RateCardInput rateCard, List<LineInput> lines, AdjustmentsInput adjustments,
                                 PolicyInput policy, PreviousInput previous) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PricingLine(String key, String role, String md, String hours, long sellRate, long costRate,
                              long amount, long costAmount) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Pricing(
            String formulaVersion, String currency, boolean vatIncluded, String rateCardId, String hoursPerMd,
            String policyStatus, String expensesState, boolean provisional, List<String> provisionalReasons,
            List<PricingLine> lines, String totalMd, String totalHours, Map<String, String> mdByRole,
            long laborPrice, long laborCost, long expenseCost, long expenseBillable, long separateAmount,
            long separateCost, Long directCost, long subtotal, long discountAmount, long discountedAmount,
            long contingencyAmount, long supplyAmount, String vatRatio, long vatAmount, long totalWithVat,
            Long profit, String profitRatio, String markupRatio, String mdDelta, Long supplyDelta, Long surchargeAmount) {
    }

    /** status: OK 또는 NEEDS_INPUT(단가 누락, pricing=null) */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PricingResult(String status, List<String> missing, Pricing pricing) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CalendarInput(BigDecimal dailyEffectiveHours, List<Integer> workdays, List<String> holidays) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ScheduleRequest(List<LineInput> lines, BigDecimal hoursPerMd, CalendarInput calendar,
                                  String asOf, String endDate, String endBasis) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ScheduleLine(String key, String role, String hours, int workBusinessDays) {
    }

    /** 37번(소요 영업일)·42번(남은 영업일)만 계산한다. 시작·완료일과 일정 영향은 항상 null이다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ScheduleResult(
            List<ScheduleLine> lines, Map<String, Integer> workBusinessDaysByRole, String dailyEffectiveHours,
            boolean assumedFullTime, boolean holidaysApplied, String asOf, String endDate,
            Integer remainingBusinessDays, String remainingBasis, String startDate, String estimatedEndDate,
            Integer impactBusinessDays, String unavailableReason) {
    }

    /** AI Server → Backend 계산 요청. 단가표·정책은 Backend가 읽는다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CalculationRequest(String rateCardId, String projectId, List<LineInput> lines,
                                     AdjustmentsInput adjustments, PreviousInput previous) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ValidationRequest(JsonNode pricing, String projectId, String rateCardId,
                                    Boolean current, Boolean requireConfirmed) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ValidationResponse(boolean valid, String snapshotId) {}

    /** 기존 Agent3 Totals 계약. 계산과 반올림은 Backend만 담당한다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record LaborTotals(double md, Map<String, Double> mdByRole, long cost, long price,
                              BigDecimal margin, String currency, boolean vatIncluded, String rateCardId) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CalculationResponse(String status, List<String> missing, Pricing pricing, ScheduleResult schedule,
                                      Map<String, Object> snapshot) {
        public CalculationResponse(String status, List<String> missing, Pricing pricing, ScheduleResult schedule) {
            this(status, missing, pricing, schedule, null);
        }
    }
}
