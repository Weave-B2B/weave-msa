package com.weave.estimate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.dto.CalculationDtos.CalculationRequest;
import com.weave.estimate.dto.CalculationDtos.CalculationResponse;
import com.weave.estimate.dto.CalculationDtos.LineInput;
import com.weave.estimate.dto.CalculationDtos.PreviousInput;
import com.weave.estimate.dto.EstimateDtos.EstimateLineResponse;
import com.weave.global.exception.BusinessException;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import com.weave.estimate.integration.EstimateProjectGateway;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EstimateCalculationServiceTest {

    private final UUID projectId = UUID.randomUUID();
    private final UUID rateCardId = UUID.randomUUID();
    private final EstimateProjectGateway projectFacade = mock(EstimateProjectGateway.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-17T03:00:00Z"), ZoneOffset.UTC);

    private EstimateCalculationService service(String status, boolean require) {
        return new EstimateCalculationService(projectFacade,
                new CalcPolicyProperties(status, true, new BigDecimal("0.10"), "HALF_UP", null, null, require), clock);
    }

    private RateCardSnapshot card() {
        return new RateCardSnapshot(rateCardId, new BigDecimal("8"), List.of(
                new RoleRate("FE", new BigDecimal("450000"), new BigDecimal("650000")),
                new RoleRate("BE", new BigDecimal("500000"), new BigDecimal("700000"))));
    }

    private EstimateLineResponse line(String role, String md, String cost, String price) {
        UUID id = UUID.randomUUID();
        return new EstimateLineResponse(id, id, UUID.randomUUID(), role, "task", new BigDecimal(md),
                new BigDecimal(cost), new BigDecimal(price), BigDecimal.ZERO, BigDecimal.ZERO, "", null, "DRAFT",
                null, OffsetDateTime.now(), UUID.randomUUID(), null, null);
    }

    @Test
    void oldCalculationRemainsRestorableAfterRateCardChanges() {
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(card()));
        var service = service("CONFIRMED", false);
        var calculation = service.calculate(new CalculationRequest(rateCardId.toString(), projectId.toString(),
                List.of(new LineInput("L1", "BE", BigDecimal.ONE, null, null)), null, null));
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var pricing = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(calculation.pricing());
        calculation.snapshot().forEach((key, value) -> pricing.set(key, mapper.valueToTree(value)));
        when(projectFacade.findCurrentRateCard(projectId)).thenReturn(Optional.of(card()));
        service.assertCurrent(pricing);

        var current = card();
        when(projectFacade.findCurrentRateCard(projectId)).thenReturn(Optional.of(new RateCardSnapshot(
                UUID.randomUUID(), current.hoursPerMd(), current.roleRates())));

        service.assertCurrent(pricing);
        assertThat(service.restore(pricing, projectId).pricing().rateCardId()).isEqualTo(rateCardId.toString());
    }

    @Test
    void rejectsForeignOrMissingCurrencyBeforeNewCalculation() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var missing = mapper.readValue("{\"rateCardVersionId\":\"" + rateCardId + "\",\"hoursPerMd\":8,\"roleRates\":[]}", RateCardSnapshot.class);
        assertThat(missing.rateCurrency()).isNull();
        var krw = mapper.readValue("{\"rateCardVersionId\":\"" + rateCardId + "\",\"hoursPerMd\":8,\"roleRates\":[],\"rateCurrency\":\"KRW\"}", RateCardSnapshot.class);
        assertThat(krw.rateCurrency()).isEqualTo("KRW");
        var request = new CalculationRequest(rateCardId.toString(), projectId.toString(),
                List.of(new LineInput("L1", "BE", BigDecimal.ONE, null, null)), null, null);
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(missing));
        assertThatThrownBy(() -> service("CONFIRMED", false).calculate(request)).isInstanceOf(BusinessException.class).hasMessageContaining("KRW");
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(new RateCardSnapshot(rateCardId, BigDecimal.valueOf(8), List.of(), "USD")));
        assertThatThrownBy(() -> service("CONFIRMED", false).calculate(request)).isInstanceOf(BusinessException.class).hasMessageContaining("KRW");
    }

    @Test
    @DisplayName("AI 요청: Backend 단가표로 공급가액·부가세·소요 영업일을 계산하고 정책 상태·경비 미입력은 잠정 사유가 아니다")
    void calculatesFromBackendRateCard() {
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(card()));
        CalculationResponse response = service("SYNTHETIC", false).calculate(new CalculationRequest(
                rateCardId.toString(), projectId.toString(),
                List.of(new LineInput("E1L1", "FE", new BigDecimal("1.0"), null, null),
                        new LineInput("E2L1", "BE", new BigDecimal("2.0"), null, null)), null, null));

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.pricing().laborPrice()).isEqualTo(2_050_000L);
        assertThat(response.pricing().supplyAmount()).isEqualTo(2_050_000L);
        assertThat(response.pricing().vatAmount()).isEqualTo(205_000L);
        assertThat(response.pricing().totalWithVat()).isEqualTo(2_255_000L);
        assertThat(response.pricing().provisional()).isFalse();
        assertThat(response.pricing().provisionalReasons()).isEmpty();
        assertThat(response.schedule().workBusinessDaysByRole()).containsEntry("FE", 1).containsEntry("BE", 2);
        assertThat(response.schedule().asOf()).isEqualTo("2026-11-17");
        assertThat(response.schedule().estimatedEndDate()).isNull();
        assertThat(response.schedule().impactBusinessDays()).isNull();
    }


    @Test
    @DisplayName("단가표에 없는 직군은 임의 단가를 쓰지 않고 NEEDS_INPUT")
    void missingRateNeedsInput() {
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(card()));
        CalculationResponse response = service("CONFIRMED", false).calculate(new CalculationRequest(
                rateCardId.toString(), projectId.toString(),
                List.of(new LineInput("L1", "QA", new BigDecimal("1.0"), null, null)), null, null));

        assertThat(response.status()).isEqualTo("NEEDS_INPUT");
        assertThat(response.missing()).containsExactly("rate:QA");
        assertThat(response.pricing()).isNull();
    }

    @Test
    @DisplayName("저장된 라인(PM 수정 반영)은 라인의 단가 스냅샷으로 계산하고 이전 대비 차이를 낸다")
    void calculatesFromStoredLineSnapshots() {
        CalculationResponse response = service("CONFIRMED", false).calculateForLines(
                List.of(line("FE", "1.5", "450000", "650000"), line("QA", "1.0", "350000", "500000")),
                new BigDecimal("8"), new PreviousInput(new BigDecimal("2.0"), new BigDecimal("1150000")));

        assertThat(response.pricing().laborPrice()).isEqualTo(1_475_000L);
        assertThat(response.pricing().laborCost()).isEqualTo(1_025_000L);
        assertThat(response.pricing().totalHours()).isEqualTo("20");
        assertThat(response.pricing().mdDelta()).isEqualTo("0.5");
        assertThat(response.pricing().supplyDelta()).isEqualTo(325_000L);
        assertThat(response.pricing().provisionalReasons()).isEmpty();
    }

    @Test
    void calculatesAndRestoresExactRateIdsForTwoGradesOfTheSameRole() {
        UUID jobRoleId = UUID.randomUUID();
        UUID junior = UUID.randomUUID();
        UUID senior = UUID.randomUUID();
        RateCardSnapshot graded = new RateCardSnapshot(rateCardId, new BigDecimal("8"), List.of(
                new RoleRate(junior, jobRoleId, "BE", "BE", new BigDecimal("300000"),
                        new BigDecimal("450000"), com.weave.estimate.dto.RateGrade.JUNIOR),
                new RoleRate(senior, jobRoleId, "BE", "BE", new BigDecimal("600000"),
                        new BigDecimal("900000"), com.weave.estimate.dto.RateGrade.SENIOR)));
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(graded));
        var result = service("CONFIRMED", false).calculate(new CalculationRequest(
                rateCardId.toString(), projectId.toString(), List.of(
                new LineInput("junior", "BE", new BigDecimal("1.5"), null, null, true, junior.toString()),
                new LineInput("senior", "BE", new BigDecimal("2"), null, null, true, senior.toString())), null, null));
        assertThat(result.pricing().lines()).extracting(line -> line.amount())
                .containsExactly(675_000L, 1_800_000L);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var pricing = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(result.pricing());
        result.snapshot().forEach((key, value) -> pricing.set(key, mapper.valueToTree(value)));
        assertThat(pricing.at("/inputs/request/lines/1/role_rate_id").asText()).isEqualTo(senior.toString());
        when(projectFacade.findRateCardByRoleRateId(junior)).thenReturn(Optional.of(graded));
        when(projectFacade.findRateCardByRoleRateId(senior)).thenReturn(Optional.of(graded));
        assertThat(service("CONFIRMED", false).restore(pricing, projectId).pricing().laborPrice())
                .isEqualTo(2_475_000L);
    }

    @Test
    @DisplayName("잘못된 입력은 400 계열 업무 오류로 거부")
    void rejectsInvalidInput() {
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(card()));
        assertThatThrownBy(() -> service("CONFIRMED", false).calculate(new CalculationRequest(
                rateCardId.toString(), projectId.toString(),
                List.of(new LineInput("L1", "FE", new BigDecimal("0.3"), null, null)), null, null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service("CONFIRMED", false).calculate(new CalculationRequest(
                "not-a-uuid", projectId.toString(), List.of(), null, null)))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"amount", "inputs", "project", "rate", "policy", "unconfirmed"})
    @DisplayName("공식 검증 API는 AI의 재계산 없이도 변조·과거 정책·미확정 승인을 차단")
    void validatesAllApprovalBoundaries(String change) {
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(card()));
        var service = service("CONFIRMED", false);
        var calculated = service.calculate(new CalculationRequest(rateCardId.toString(), projectId.toString(),
                List.of(new LineInput("L1", "BE", new BigDecimal("2"), null, null)),
                new com.weave.estimate.dto.CalculationDtos.AdjustmentsInput("CONFIRMED_NONE", null, null, null), null));
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var p = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(calculated.pricing());
        var initialP = p;
        calculated.snapshot().forEach((k, v) -> initialP.set(k, mapper.valueToTree(v)));
        var request = new com.weave.estimate.dto.CalculationDtos.ValidationRequest(p, projectId.toString(),
                rateCardId.toString(), true, true);
        assertThat(service.validate(request).valid()).isTrue();
        switch (change) {
            case "amount" -> p.put("supply_amount", 1);
            case "inputs" -> ((com.fasterxml.jackson.databind.node.ObjectNode) p.path("inputs")).put("as_of", "2020-01-01");
            case "project" -> request = new com.weave.estimate.dto.CalculationDtos.ValidationRequest(p, UUID.randomUUID().toString(), rateCardId.toString(), true, true);
            case "rate" -> request = new com.weave.estimate.dto.CalculationDtos.ValidationRequest(p, projectId.toString(), UUID.randomUUID().toString(), true, true);
            case "policy" -> service = service("UNCONFIRMED", false);
            case "unconfirmed" -> {
                // 원가를 모르는 별도 항목만 잠정 사유로 남는다.
                var provisional = service.calculate(new CalculationRequest(rateCardId.toString(), projectId.toString(),
                        List.of(new LineInput("L1", "BE", new BigDecimal("2"), null, null)), new com.weave.estimate.dto.CalculationDtos.AdjustmentsInput("CONFIRMED_NONE", null, List.of(new com.weave.estimate.dto.CalculationDtos.SeparateItemInput("별도 항목", new BigDecimal("100000"), null)), null), null));
                p = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(provisional.pricing());
                var finalP = p;
                provisional.snapshot().forEach((k, v) -> finalP.set(k, mapper.valueToTree(v)));
                request = new com.weave.estimate.dto.CalculationDtos.ValidationRequest(p, projectId.toString(), rateCardId.toString(), true, true);
            }
        }
        var validator = service;
        var submitted = request;
        assertThatThrownBy(() -> validator.validate(submitted)).isInstanceOf(BusinessException.class);
    }
}
