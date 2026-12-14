package com.weave.estimate.calc;

import com.weave.estimate.dto.CalculationDtos.AdjustmentsInput;
import com.weave.estimate.dto.CalculationDtos.ContingencyPolicy;
import com.weave.estimate.dto.CalculationDtos.DiscountInput;
import com.weave.estimate.dto.CalculationDtos.ExpenseInput;
import com.weave.estimate.dto.CalculationDtos.LineInput;
import com.weave.estimate.dto.CalculationDtos.PolicyInput;
import com.weave.estimate.dto.CalculationDtos.Pricing;
import com.weave.estimate.dto.CalculationDtos.PricingLine;
import com.weave.estimate.dto.CalculationDtos.PricingRequest;
import com.weave.estimate.dto.CalculationDtos.PricingResult;
import com.weave.estimate.dto.CalculationDtos.RateInput;
import com.weave.estimate.dto.CalculationDtos.SeparateItemInput;
import com.weave.estimate.dto.CalculationDtos.VatPolicy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 계산식 v1 공식 계산기(요청 전체 단위). 순수 함수이며 DB·시간을 읽지 않는다.
 *
 * <p>순서: 작업·직군별 인건비 → 경비·별도 견적 항목 → 할인 → 예비비 → 공급가액 → 부가세.
 * 보고하는 금액마다 원 단위로 1회만 반올림하고, 작업별 금액은 표시용이다(합계는 미반올림 합을 반올림).
 * 견적액은 공급가액(VAT 별도)이며 이익·이익률·마크업률은 공급가액 기준이다.
 * Backend의 단일 공식이며 골든 벡터로 검증한다. AI는 공식 계산 API의 응답만 사용한다.
 */
public final class PricingCalculator {

    public static final String FORMULA_VERSION = "calc-v1";
    private static final List<String> ROLES = List.of("PM", "UX", "FE", "BE", "QA", "AI", "INFRA", "SEC", "DEVOPS", "DBA", "SRE");
    private static final Set<String> POLICY_STATUSES = Set.of("SYNTHETIC", "UNCONFIRMED", "CONFIRMED");
    private static final Set<String> EXPENSE_STATES = Set.of("NOT_ENTERED", "CONFIRMED_NONE", "ENTERED");
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal MAX_HOURS = BigDecimal.valueOf(24);

    private PricingCalculator() {
    }

    public static PricingResult calculate(PricingRequest request) {
        if (request == null || request.rateCard() == null || request.rateCard().rates() == null) {
            throw invalid("rate_card.rates is required");
        }
        Map<String, RateInput> rates = request.rateCard().rates();
        PolicyInput policy = request.policy() == null ? new PolicyInput(null, null, null, null) : request.policy();
        String status = policy.status() == null ? "UNCONFIRMED" : policy.status();
        if (!POLICY_STATUSES.contains(status)) throw invalid("unknown policy status " + status);
        BigDecimal hoursPerMd = request.rateCard().hoursPerMd() != null ? request.rateCard().hoursPerMd()
                : policy.hoursPerMd() != null ? policy.hoursPerMd() : BigDecimal.valueOf(8);
        if (hoursPerMd.signum() <= 0 || hoursPerMd.compareTo(MAX_HOURS) > 0) {
            throw invalid("hours_per_md must be within (0, 24]");
        }
        if (request.lines() == null) throw invalid("lines must be a list");

        Set<String> keys = new HashSet<>();
        List<String[]> parsedKeys = new ArrayList<>();
        Set<String> missing = new TreeSet<>();
        int position = 0;
        for (LineInput line : request.lines()) {
            position++;
            if (line == null || line.role() == null || line.md() == null) throw invalid("lines require role and md");
            if (!ROLES.contains(line.role())) throw invalid("unknown role " + line.role());
            BigDecimal md = line.md();
            if (md.signum() < 0 || md.multiply(BigDecimal.valueOf(4)).remainder(BigDecimal.ONE).signum() != 0) {
                throw invalid("md must be >=0 in 0.25 steps: " + md.toPlainString());
            }
            String key = line.key() == null || line.key().isBlank() ? "L" + position : line.key();
            if (!keys.add(key)) throw invalid("duplicate line key " + key);
            parsedKeys.add(new String[]{key});
            if (md.signum() > 0 && (sellRate(line, rates) == null || costRate(line, rates) == null)) {
                missing.add("rate:" + line.role());
            }
        }
        if (!missing.isEmpty()) return new PricingResult("NEEDS_INPUT", List.copyOf(missing), null);

        AdjustmentsInput adjustments = request.adjustments() == null
                ? new AdjustmentsInput(null, null, null, null) : request.adjustments();
        String expensesState = adjustments.expensesState() == null ? "NOT_ENTERED" : adjustments.expensesState();
        if (!EXPENSE_STATES.contains(expensesState)) throw invalid("unknown expenses_state " + expensesState);
        List<ExpenseInput> expenses = adjustments.expenses() == null ? List.of() : adjustments.expenses();
        if (!expenses.isEmpty() && !"ENTERED".equals(expensesState)) {
            throw invalid("expenses require expenses_state=ENTERED");
        }
        if ("ENTERED".equals(expensesState) && expenses.isEmpty()) {
            throw invalid("expenses_state=ENTERED requires at least one expense");
        }

        List<PricingLine> lines = new ArrayList<>();
        Map<String, BigDecimal> mdByRole = new LinkedHashMap<>();
        BigDecimal laborPrice = BigDecimal.ZERO, laborCost = BigDecimal.ZERO, totalMd = BigDecimal.ZERO;
        for (int i = 0; i < request.lines().size(); i++) {
            LineInput line = request.lines().get(i);
            BigDecimal md = line.md();
            BigDecimal sell = orZero(sellRate(line, rates)), cost = orZero(costRate(line, rates));
            if (sell.signum() < 0 || cost.signum() < 0) throw invalid("rates must be >= 0");
            laborPrice = laborPrice.add(md.multiply(sell));
            laborCost = laborCost.add(md.multiply(cost));
            totalMd = totalMd.add(md);
            mdByRole.merge(line.role(), md, BigDecimal::add);
            lines.add(new PricingLine(parsedKeys.get(i)[0], line.role(), num(md), num(md.multiply(hoursPerMd)),
                    won(sell), won(cost), won(md.multiply(sell)), won(md.multiply(cost))));
        }
        long laborPriceWon = won(laborPrice), laborCostWon = won(laborCost);

        boolean costUnknown = false;
        BigDecimal expenseCost = BigDecimal.ZERO, expenseBillable = BigDecimal.ZERO;
        for (ExpenseInput expense : expenses) {
            if (expense == null) throw invalid("expense must be an object");
            if (expense.internalCost() == null) costUnknown = true;
            expenseCost = expenseCost.add(amount(orZero(expense.internalCost()), "expense internal_cost"));
            boolean billable = Boolean.TRUE.equals(expense.billable());
            boolean hasRatio = expense.markupRatio() != null, hasAmount = expense.markupAmount() != null;
            if (hasRatio && hasAmount) throw invalid("expense markup accepts either ratio or amount");
            if (!billable) {
                if ((expense.billableAmount() != null && expense.billableAmount().signum() != 0) || hasRatio || hasAmount) {
                    throw invalid("non-billable expense cannot carry a billable amount or markup");
                }
                continue;
            }
            if (expense.billableAmount() == null) throw invalid("expense billable_amount must be a number");
            BigDecimal base = amount(expense.billableAmount(), "expense billable_amount");
            BigDecimal markup = hasRatio ? base.multiply(ratio(expense.markupRatio(), "expense markup_ratio"))
                    : hasAmount ? amount(expense.markupAmount(), "expense markup_amount") : BigDecimal.ZERO;
            expenseBillable = expenseBillable.add(base).add(markup);
        }
        long expenseCostWon = won(expenseCost), expenseBillableWon = won(expenseBillable);

        BigDecimal separateAmount = BigDecimal.ZERO, separateCost = BigDecimal.ZERO;
        if (adjustments.separateItems() != null) {
            for (SeparateItemInput item : adjustments.separateItems()) {
                if (item == null || item.amount() == null) throw invalid("separate item amount must be a number");
                separateAmount = separateAmount.add(amount(item.amount(), "separate item amount"));
                if (item.cost() == null) costUnknown = true;
                separateCost = separateCost.add(amount(orZero(item.cost()), "separate item cost"));
            }
        }
        long separateAmountWon = won(separateAmount), separateCostWon = won(separateCost);

        long subtotal = laborPriceWon + expenseBillableWon + separateAmountWon;
        long discountWon = 0;
        DiscountInput discount = adjustments.discount();
        if (discount != null) {
            boolean hasAmount = discount.amount() != null, hasRatio = discount.ratio() != null;
            if (hasAmount == hasRatio) throw invalid("discount requires exactly one of amount or ratio");
            discountWon = hasAmount ? won(amount(discount.amount(), "discount amount"))
                    : won(BigDecimal.valueOf(subtotal).multiply(ratio(discount.ratio(), "discount ratio")));
            if (discountWon > subtotal) throw invalid("discount cannot exceed the subtotal");
        }
        long discounted = subtotal - discountWon;

        ContingencyPolicy contingency = policy.contingency();
        if (contingency != null && contingency.base() != null && !"DISCOUNTED".equals(contingency.base())) {
            throw invalid("contingency base must be DISCOUNTED in calc-v1");
        }
        long contingencyWon = contingency == null || contingency.ratio() == null ? 0
                : won(BigDecimal.valueOf(discounted).multiply(ratio(contingency.ratio(), "contingency ratio")));
        BigDecimal surchargeRatio = adjustments.surchargeRatio() == null ? BigDecimal.ZERO : ratio(adjustments.surchargeRatio(), "surcharge_ratio");
        long surcharge = won(BigDecimal.valueOf(discounted).multiply(surchargeRatio));
        long grossBase = discounted + contingencyWon + surcharge;
        long supply = grossBase;
        String quoteVatMode = adjustments.vatMode() == null ? "EXCLUSIVE" : adjustments.vatMode();
        if (!Set.of("EXCLUSIVE", "INCLUSIVE", "EXEMPT").contains(quoteVatMode)) throw invalid("unknown vat_mode");

        VatPolicy vat = policy.vat();
        boolean taxable = !"EXEMPT".equals(quoteVatMode) && (vat == null || vat.taxable() == null || vat.taxable());
        String vatRounding = vat == null || vat.rounding() == null ? "HALF_UP" : vat.rounding();
        RoundingMode vatMode = switch (vatRounding) {
            case "HALF_UP" -> RoundingMode.HALF_UP;
            case "DOWN" -> RoundingMode.DOWN;
            default -> throw invalid("unknown vat rounding " + vatRounding);
        };
        BigDecimal vatRatio = !taxable ? BigDecimal.ZERO
                : ratio(vat == null || vat.ratio() == null ? new BigDecimal("0.10") : vat.ratio(), "vat ratio");
        boolean inclusive = "INCLUSIVE".equals(quoteVatMode);
        if (inclusive) supply = BigDecimal.valueOf(grossBase).divide(BigDecimal.ONE.add(vatRatio), 0, vatMode).longValueExact();
        long vatWon = inclusive ? grossBase - supply : BigDecimal.valueOf(supply).multiply(vatRatio).setScale(0, vatMode).longValueExact();

        long directCost = laborCostWon + expenseCostWon + separateCostWon;
        long profit = supply - directCost;
        String profitRatio = supply == 0 ? null : ratioOut(profit, supply);
        String markupRatio = directCost == 0 ? null : ratioOut(profit, directCost);

        List<String> reasons = new ArrayList<>();
        if (!"CONFIRMED".equals(status)) reasons.add("policy:" + status);
        if ("NOT_ENTERED".equals(expensesState)) reasons.add("expenses:NOT_ENTERED");
        if (costUnknown) reasons.add("cost:NOT_ENTERED");
        String mdDelta = request.previous() == null || request.previous().totalMd() == null ? null
                : num(totalMd.subtract(request.previous().totalMd()));
        Long supplyDelta = request.previous() == null || request.previous().supplyAmount() == null ? null
                : supply - won(request.previous().supplyAmount());

        Map<String, String> mdByRoleOut = new LinkedHashMap<>();
        for (String role : ROLES) {
            if (mdByRole.containsKey(role)) mdByRoleOut.put(role, num(mdByRole.get(role)));
        }
        return new PricingResult("OK", List.of(), new Pricing(
                FORMULA_VERSION, "KRW", inclusive, request.rateCard().id(), num(hoursPerMd), status, expensesState,
                !reasons.isEmpty(), List.copyOf(reasons), List.copyOf(lines), num(totalMd),
                num(totalMd.multiply(hoursPerMd)), mdByRoleOut, laborPriceWon, laborCostWon, expenseCostWon,
                expenseBillableWon, separateAmountWon, separateCostWon, costUnknown ? null : directCost, subtotal, discountWon,
                discounted, contingencyWon, supply, num(vatRatio), vatWon, supply + vatWon, costUnknown ? null : profit, costUnknown ? null : profitRatio,
                costUnknown ? null : markupRatio, mdDelta, supplyDelta, surcharge == 0 ? null : surcharge));
    }

    private static BigDecimal sellRate(LineInput line, Map<String, RateInput> rates) {
        if (Boolean.FALSE.equals(line.billable())) return BigDecimal.ZERO;
        if (line.sellRate() != null) return line.sellRate();
        RateInput rate = rates.get(line.roleRateId() == null ? line.role() : line.roleRateId());
        return rate == null ? null : rate.price();
    }

    private static BigDecimal costRate(LineInput line, Map<String, RateInput> rates) {
        if (line.costRate() != null) return line.costRate();
        RateInput rate = rates.get(line.roleRateId() == null ? line.role() : line.roleRateId());
        return rate == null ? null : rate.cost();
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** 입력 금액: 0 이상의 원 단위 정수 */
    private static BigDecimal amount(BigDecimal value, String name) {
        if (value.signum() < 0) throw invalid(name + " must be >= 0");
        if (value.remainder(BigDecimal.ONE).signum() != 0) throw invalid(name + " must be a whole KRW amount");
        return value;
    }

    private static BigDecimal ratio(BigDecimal value, String name) {
        if (value.signum() < 0 || value.compareTo(BigDecimal.ONE) > 0) throw invalid(name + " must be between 0 and 1");
        return value;
    }

    static long won(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    static String num(BigDecimal value) {
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }

    private static String ratioOut(long numerator, long denominator) {
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 4, RoundingMode.HALF_UP)
                .toPlainString();
    }

    private static CalculationInputException invalid(String message) {
        return new CalculationInputException(message);
    }
}
