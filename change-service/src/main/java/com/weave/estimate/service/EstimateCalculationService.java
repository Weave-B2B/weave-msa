package com.weave.estimate.service;

import com.weave.estimate.calc.BusinessDayCalculator;
import com.weave.estimate.calc.CalculationInputException;
import com.weave.estimate.calc.PricingCalculator;
import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.dto.CalculationDtos.AdjustmentsInput;
import com.weave.estimate.dto.CalculationDtos.CalculationRequest;
import com.weave.estimate.dto.CalculationDtos.CalculationResponse;
import com.weave.estimate.dto.CalculationDtos.CalendarInput;
import com.weave.estimate.dto.CalculationDtos.ContingencyPolicy;
import com.weave.estimate.dto.CalculationDtos.LineInput;
import com.weave.estimate.dto.CalculationDtos.PolicyInput;
import com.weave.estimate.dto.CalculationDtos.PreviousInput;
import com.weave.estimate.dto.CalculationDtos.PricingRequest;
import com.weave.estimate.dto.CalculationDtos.PricingResult;
import com.weave.estimate.dto.CalculationDtos.RateCardInput;
import com.weave.estimate.dto.CalculationDtos.RateInput;
import com.weave.estimate.dto.CalculationDtos.ScheduleRequest;
import com.weave.estimate.dto.CalculationDtos.VatPolicy;
import com.weave.estimate.dto.CalculationDtos.LaborTotals;
import com.weave.estimate.dto.CalculationDtos.ValidationRequest;
import com.weave.estimate.dto.CalculationDtos.ValidationResponse;
import com.weave.estimate.dto.EstimateDtos.EstimateLineResponse;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import com.weave.estimate.dto.RateGrade;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.integration.EstimateProjectGateway;
import java.math.BigDecimal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.estimate.calc.CalculationFingerprint;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

/**
 * 계산식 v1 공식 계산 진입점. AI Server 요청과 저장된 산정 라인(PM 수정 포함)이 같은 계산기·정책을 쓴다.
 * 입력 미확정은 잠정 상태로 보존하고 PM 조정과 승인 검증에도 동일 공식을 적용한다.
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(CalcPolicyProperties.class)
public class EstimateCalculationService {

    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final AdjustmentsInput NOT_ENTERED = new AdjustmentsInput("NOT_ENTERED", null, null, null);

    private final EstimateProjectGateway projectFacade;
    private final CalcPolicyProperties properties;
    private final Clock clock;

    public PolicyInput policy() {
        return new PolicyInput(properties.policyStatus(), null,
                new VatPolicy(properties.vatTaxable(), properties.vatRatio(), properties.vatRounding()),
                new ContingencyPolicy(properties.contingencyRatio(), "DISCOUNTED"));
    }

    public boolean requireConfirmedPolicy() {
        return properties.requireConfirmedPolicy();
    }

    /** AI Server 계산 요청: 단가표는 Backend가 읽는다. */
    public CalculationResponse calculate(CalculationRequest request) {
        if (request == null || request.lines() == null) throw invalid("lines가 필요합니다.");
        UUID projectId = uuid(request.projectId(), "project_id");
        UUID rateCardId = uuid(request.rateCardId(), "rate_card_id");
        RateCardSnapshot card = projectFacade.findRateCardById(projectId, rateCardId)
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND,
                        "프로젝트의 단가표를 찾을 수 없습니다: " + rateCardId));
        card.requireKrw();
        // 외부 입력은 DB 단가표를 우회하는 행별 단가를 지정할 수 없다.
        if (request.lines().stream().anyMatch(l -> l == null || l.sellRate() != null || l.costRate() != null)) {
            throw invalid("외부 계산 요청에는 행 단가를 지정할 수 없습니다.");
        }
        boolean includeRateIds = usesRateIds(card, request.lines());
        RateCardInput rateCard = snapshotRateCard(card, includeRateIds);
        var lines = request.lines().stream().map(line -> resolveLineRate(card, line, includeRateIds)).toList();
        return run(rateCard, lines,
                request.adjustments(), request.previous(), policy(), request.projectId(), LocalDate.now(clock.withZone(ZONE)).toString());
    }

    private static boolean usesRateIds(RateCardSnapshot card, List<LineInput> lines) {
        return card.roleRates().stream().anyMatch(rate -> rate.grade() != RateGrade.UNSPECIFIED)
                || lines.stream().anyMatch(line -> line.roleRateId() != null);
    }

    private static RateCardInput snapshotRateCard(RateCardSnapshot card, boolean includeRateIds) {
        Map<String, List<RoleRate>> byRole = card.roleRates().stream()
                .collect(java.util.stream.Collectors.groupingBy(RoleRate::jobRoleCode));
        Map<String, RateInput> rates = new LinkedHashMap<>();
        byRole.forEach((role, matches) -> {
            if (matches.size() == 1) {
                var rate = matches.getFirst();
                rates.put(role, new RateInput(rate.internalRate(), rate.sellingRate()));
            }
            if (includeRateIds) matches.stream().filter(rate -> rate.roleRateId() != null).forEach(rate -> rates.put(
                    rate.roleRateId().toString(), new RateInput(rate.internalRate(), rate.sellingRate())));
        });
        return new RateCardInput(card.rateCardVersionId().toString(), card.hoursPerMd(), rates);
    }

    private static LineInput resolveLineRate(RateCardSnapshot card, LineInput line, boolean includeRateIds) {
        if (line.role() == null) throw invalid("lines require role and md");
        var matches = card.roleRates().stream().filter(rate -> rate.jobRoleCode().equals(line.role())).toList();
        if (matches.isEmpty() && line.roleRateId() == null) return line;
        UUID rateId = line.roleRateId() == null ? null : uuid(line.roleRateId(), "role_rate_id");
        var selected = EstimateRateSelection.select(matches, rateId, null, line.role());
        return new LineInput(line.key(), line.role(), line.md(), line.sellRate(), line.costRate(), line.billable(),
                includeRateIds ? selected.roleRateId().toString() : null);
    }

    /** 항목별 인건비도 공식 계산기를 재사용한다. 경비·할인·VAT는 요청 전체 계산에서만 적용한다. */
    public Object laborTotals(CalculationRequest request) {
        if (request == null) throw invalid("계산 요청이 필요합니다.");
        var response = calculate(new CalculationRequest(request.rateCardId(), request.projectId(), request.lines(),
                new AdjustmentsInput("CONFIRMED_NONE", null, null, null), null));
        if (response.pricing() == null) return response;
        return laborTotals(response.pricing());
    }

    public static LaborTotals laborTotals(com.weave.estimate.dto.CalculationDtos.Pricing p) {
        var byRole = new LinkedHashMap<String, Double>();
        p.mdByRole().forEach((role, md) -> byRole.put(role, new BigDecimal(md).doubleValue()));
        BigDecimal margin = p.laborPrice() == 0 ? null : BigDecimal.valueOf(p.laborPrice())
                .subtract(BigDecimal.valueOf(p.laborCost()))
                .divide(BigDecimal.valueOf(p.laborPrice()), 4, java.math.RoundingMode.HALF_UP);
        return new LaborTotals(new BigDecimal(p.totalMd()).doubleValue(), byRole, p.laborCost(), p.laborPrice(),
                margin, p.currency(), false, p.rateCardId());
    }

    /** AI가 공식을 복제하지 않고 스냅샷·실제 단가표·현재 정책을 검증받는 경로. */
    public ValidationResponse validate(ValidationRequest request) {
        if (request == null || request.pricing() == null || !request.pricing().isObject()) {
            throw invalid("계산 스냅샷이 필요합니다.");
        }
        var restored = restore(request.pricing(), uuid(request.projectId(), "project_id"));
        if (!restored.pricing().rateCardId().equals(request.rateCardId())) throw invalid("산정 단가표가 다릅니다.");
        if (!Boolean.FALSE.equals(request.current())) assertCurrent(request.pricing());
        if ((requireConfirmedPolicy() || Boolean.TRUE.equals(request.requireConfirmed())) && restored.pricing().provisional()) {
            throw new BusinessException(EstimateErrorCode.CALCULATION_CONFIRMATION_REQUIRED);
        }
        return new ValidationResponse(true, request.pricing().path("snapshot_id").asText());
    }

    /** 저장된 산정 라인(단가 스냅샷 포함)으로 계산한다. 라인이 없으면 null. */
    public CalculationResponse calculateForLines(List<EstimateLineResponse> lines, BigDecimal hoursPerMd,
                                                 PreviousInput previous) {
        if (lines == null || lines.isEmpty()) return null;
        List<LineInput> inputs = new ArrayList<>();
        for (EstimateLineResponse line : lines) {
            if (line.jobRoleCode() == null) throw invalid("직군이 없는 산정 라인은 계산할 수 없습니다.");
            inputs.add(new LineInput(line.estimateLineId().toString(), line.jobRoleCode(), line.estimatedMd(),
                    line.sellingRateSnapshot(), line.internalRateSnapshot(), line.billable()));
        }
        // hoursPerMd가 null이면 계산기 기본값(8시간)을 쓴다.
        return run(new RateCardInput(null, hoursPerMd, Map.of()), inputs, null, previous, policy(), null, LocalDate.now(clock.withZone(ZONE)).toString());
    }

    /** PM edits preserve the captured policy/adjustments; confirmation is an explicit separate action. */
    public CalculationResponse recalculate(List<EstimateLineResponse> lines, BigDecimal hoursPerMd,
                                          PreviousInput previous, JsonNode captured, boolean refreshPolicy,
                                          AdjustmentsInput adjustments) {
        if (captured == null || !captured.path("inputs").path("request").isObject()) {
            if (!refreshPolicy) return calculateForLines(lines, hoursPerMd, previous);
            throw invalid("계산 입력 스냅샷이 없습니다. 먼저 영향 산정을 다시 실행해주세요.");
        }
        try {
            JsonNode inputs = captured.path("inputs");
            var old = JSON.treeToValue(inputs.path("request"), PricingRequest.class);
            boolean useRateIds = old.lines().stream().anyMatch(line -> line.roleRateId() != null);
            var rows = lines.stream().map(l -> new LineInput(l.estimateLineId().toString(), l.jobRoleCode(),
                    l.estimatedMd(), l.sellingRateSnapshot(), l.internalRateSnapshot(), l.billable(),
                    useRateIds && l.roleRateId() != null ? l.roleRateId().toString() : null)).toList();
            return run(old.rateCard(), rows, adjustments != null ? adjustments : old.adjustments(), previous,
                    refreshPolicy ? policy() : old.policy(), inputs.path("project_id").asText(null), inputs.path("as_of").asText(),
                    refreshPolicy ? new CalendarInput(properties.dailyEffectiveHours(),null,null) : JSON.treeToValue(inputs.path("calendar"), CalendarInput.class));
        } catch (java.io.IOException e) { throw invalid("계산 입력 스냅샷을 읽을 수 없습니다."); }
    }

    public CalculationResponse restore(JsonNode pricing, UUID projectId) {
        try {
            JsonNode inputs = pricing.path("inputs");
            if (!"calc-v1".equals(pricing.path("formula_version").asText())
                    || !pricing.path("input_hash").asText().equals(pricing.path("snapshot_id").asText())
                    || !inputs.path("request").isObject() || !projectId.toString().equals(inputs.path("project_id").asText())
                    || !CalculationFingerprint.hash(inputs).equals(pricing.path("input_hash").asText())) {
                throw invalid("계산 입력 스냅샷이 없거나 일치하지 않습니다.");
            }
            PricingRequest request = JSON.treeToValue(inputs.path("request"), PricingRequest.class);
            if (request.rateCard() == null || request.rateCard().rates() == null
                    || request.lines() == null || request.lines().stream().anyMatch(java.util.Objects::isNull)) {
                throw invalid("계산 스냅샷의 단가표·항목이 없습니다.");
            }
            UUID cardId = uuid(request.rateCard().id(), "rate_card_id");
            var card = projectFacade.findRateCardById(projectId, cardId)
                    .orElseThrow(() -> new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND));
            boolean includeRateIds = request.lines().stream().anyMatch(line -> line.roleRateId() != null)
                    || card.roleRates().stream().anyMatch(rate -> rate.roleRateId() != null
                            && request.rateCard().rates().containsKey(rate.roleRateId().toString()));
            RateCardInput expectedCard = snapshotRateCard(card, includeRateIds);
            if (!CalculationFingerprint.hash(expectedCard).equals(CalculationFingerprint.hash(request.rateCard()))) {
                throw invalid("단가표 스냅샷이 일치하지 않습니다.");
            }
            for (var line : request.lines()) {
                var resolved = resolveLineRate(card, line, includeRateIds);
                RateInput rate = expectedCard.rates().get(resolved.roleRateId() == null ? line.role() : resolved.roleRateId());
                if (rate != null && ((line.sellRate()!=null && line.sellRate().compareTo(rate.price())!=0)
                        || (line.costRate()!=null && line.costRate().compareTo(rate.cost())!=0))) throw invalid("행 단가가 단가표와 다릅니다.");
            }
            var response = run(request.rateCard(), request.lines(), request.adjustments(), request.previous(),
                    request.policy(), projectId.toString(), inputs.path("as_of").asText(), JSON.treeToValue(inputs.path("calendar"),CalendarInput.class));
            var expected = JSON.valueToTree(response.pricing());
            var submitted = JSON.valueToTree(JSON.treeToValue(pricing, com.weave.estimate.dto.CalculationDtos.Pricing.class));
            if (!CalculationFingerprint.hash(expected).equals(CalculationFingerprint.hash(submitted))
                    || !CalculationFingerprint.hash(request.policy()).equals(pricing.path("policy_hash").asText())) {
                throw invalid("계산 결과가 입력 스냅샷과 일치하지 않습니다.");
            }
            return response;
        } catch (java.io.IOException e) { throw invalid("계산 결과 스냅샷 형식이 올바르지 않습니다."); }
    }

    public void assertCurrent(JsonNode pricing) {
        assertSnapshotCurrent(pricing);
        if (requireConfirmedPolicy() && pricing.path("provisional").asBoolean(true)) {
            throw new BusinessException(EstimateErrorCode.CALCULATION_CONFIRMATION_REQUIRED);
        }
    }

    /** 미리보기는 잠정 견적을 허용하되, 계산 정책이 바뀐 스냅샷은 거절한다. */
    public void assertSnapshotCurrent(JsonNode pricing) {
        if (pricing == null || !pricing.isObject()
                || !CalculationFingerprint.hash(policy()).equals(pricing.path("policy_hash").asText())) {
            throw invalid("계산 정책이 변경되었습니다. 재계산 후 문서를 다시 생성해주세요.");
        }
        // 단가표 변경은 다음 산정에 적용한다. 저장된 산정의 입력과 단가표는
        // restore에서 원래 카드 UUID 및 입력 해시로 검증한다.
    }

    /** 두 calc-v1 스냅샷이 동일한 단가표·공수·인건비 기반인지 확인한다(상업 조건 조정만 다른 경우 허용). */
    public static boolean sameLaborBase(JsonNode left, JsonNode right) {
        if (left == null || right == null || !left.isObject() || !right.isObject()) return false;
        String leftHash = left.path("input_hash").asText("");
        if (!leftHash.isBlank() && leftHash.equals(right.path("input_hash").asText(""))) return true;
        if (!left.path("rate_card_id").asText("").equals(right.path("rate_card_id").asText(""))) return false;
        if (left.path("labor_price").asLong(Long.MIN_VALUE) != right.path("labor_price").asLong(Long.MIN_VALUE)
                || left.path("labor_cost").asLong(Long.MIN_VALUE) != right.path("labor_cost").asLong(Long.MIN_VALUE)) {
            return false;
        }
        return laborLineSignatures(left).equals(laborLineSignatures(right));
    }

    private static List<String> laborLineSignatures(JsonNode pricing) {
        List<String> keys = new ArrayList<>();
        for (JsonNode line : pricing.path("lines")) {
            keys.add(line.path("role").asText("")
                    + ":" + line.path("md").decimalValue().stripTrailingZeros().toPlainString()
                    + ":" + line.path("sell_rate").asLong()
                    + ":" + line.path("cost_rate").asLong());
        }
        keys.sort(String::compareTo);
        return keys;
    }

    private CalculationResponse run(RateCardInput card, List<LineInput> lines, AdjustmentsInput adjustments,
                                    PreviousInput previous, PolicyInput policy, String projectId, String asOf) {
        return run(card,lines,adjustments,previous,policy,projectId,asOf,new CalendarInput(properties.dailyEffectiveHours(),null,null));
    }

    private CalculationResponse run(RateCardInput card,List<LineInput> lines,AdjustmentsInput adjustments,
            PreviousInput previous,PolicyInput policy,String projectId,String asOf,CalendarInput calendar) {
        try {
            var request = new PricingRequest(card, lines, adjustments == null ? NOT_ENTERED : adjustments, policy, previous);
            PricingResult result = PricingCalculator.calculate(request);
            if (result.pricing() == null) return new CalculationResponse(result.status(), result.missing(), null, null);
            var schedule = BusinessDayCalculator.calculate(new ScheduleRequest(lines,
                    new BigDecimal(result.pricing().hoursPerMd()), calendar,
                    asOf, null, null));
            var inputs = new LinkedHashMap<String,Object>();
            inputs.put("request", request); inputs.put("project_id", projectId); inputs.put("as_of", asOf);
            inputs.put("timezone", ZONE.toString()); inputs.put("calendar", calendar);
            var snapshot = new LinkedHashMap<String,Object>();
            String hash = CalculationFingerprint.hash(inputs);
            snapshot.put("inputs", inputs); snapshot.put("input_hash", hash); snapshot.put("snapshot_id", hash);
            snapshot.put("policy_hash", CalculationFingerprint.hash(policy));
            snapshot.put("calculated_at", java.time.OffsetDateTime.now(clock).toString()); snapshot.put("calculated_by", "backend");
            return new CalculationResponse(result.status(), result.missing(), result.pricing(), schedule, snapshot);
        } catch (CalculationInputException e) { throw invalid(e.getMessage()); }
    }

    /**
     * 일정 계산(schedule-v1, 계산식 v1의 38~41번). 입력 전체와 해시를 스냅샷으로 돌려줘 같은 입력으로 재현할 수 있다.
     * 상태를 저장하지 않는다. 결과는 엑셀에 적힌 가용 시간·선행 관계를 전제로 한 가정 일정이다.
     */
    public com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult schedule(
            com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationRequest request) {
        try {
            var result = com.weave.estimate.calc.ScheduleCalculator.calculate(request);
            var snapshot = new LinkedHashMap<String, Object>();
            String hash = CalculationFingerprint.hash(request);
            snapshot.put("inputs", request);
            snapshot.put("input_hash", hash);
            snapshot.put("snapshot_id", hash);
            snapshot.put("result_hash", CalculationFingerprint.hash(withoutSnapshot(result)));
            snapshot.put("calculated_at", java.time.OffsetDateTime.now(clock).toString());
            snapshot.put("calculated_by", "backend");
            return withSnapshot(result, snapshot);
        } catch (CalculationInputException e) {
            throw invalid(e.getMessage());
        }
    }

    /** 저장된 일정 결과를 입력 스냅샷으로 다시 계산해 같은지 확인한다(변조·계산기 변경 감지). */
    public ValidationResponse validateSchedule(JsonNode plan) {
        if (plan == null || !plan.isObject() || !plan.path("snapshot").path("inputs").isObject()) {
            throw invalid("일정 계산 스냅샷이 필요합니다.");
        }
        try {
            JsonNode snapshot = plan.path("snapshot");
            var request = JSON.treeToValue(snapshot.path("inputs"),
                    com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationRequest.class);
            if (!CalculationFingerprint.hash(request).equals(snapshot.path("input_hash").asText())) {
                throw invalid("일정 입력 스냅샷이 일치하지 않습니다.");
            }
            var expected = withoutSnapshot(com.weave.estimate.calc.ScheduleCalculator.calculate(request));
            var submitted = withoutSnapshot(JSON.treeToValue(plan,
                    com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult.class));
            if (!CalculationFingerprint.hash(expected).equals(CalculationFingerprint.hash(submitted))) {
                throw invalid("일정 결과가 입력 스냅샷과 일치하지 않습니다. 재산정해주세요.");
            }
            return new ValidationResponse(true, snapshot.path("snapshot_id").asText());
        } catch (java.io.IOException e) {
            throw invalid("일정 결과 형식이 올바르지 않습니다.");
        } catch (CalculationInputException e) {
            throw invalid(e.getMessage());
        }
    }

    private static com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult withSnapshot(
            com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult r, Map<String, Object> snapshot) {
        return new com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult(r.formulaVersion(), r.startDate(),
                r.plannedEnd(), r.baseline(), r.changed(), r.changeStartDate(), r.estimatedEndDate(),
                r.impactBusinessDays(), r.impactVsBaselineBusinessDays(), r.changeHours(), r.assumptions(), snapshot);
    }

    private static com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult withoutSnapshot(
            com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult r) {
        return withSnapshot(r, null);
    }

    private static UUID uuid(String value, String name) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw invalid(name + "는 UUID여야 합니다.");
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(GlobalErrorCode.INVALID_INPUT, "계산 입력 오류: " + message);
    }
}
