package com.weave.estimate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.dto.CalculationDtos.*;
import com.weave.estimate.entity.EstimateCalculationSnapshot;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.estimate.repository.EstimateCalculationSnapshotRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

/** PM 금액 확정 API: 합성 정책 금액 확인을 기록하고, 같은 금액일 때만 최종 검토 검사를 통과시킨다. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EstimatePricingConfirmTest {
    @Mock EstimateProjectGateway projects;
    @Mock ChangeRequestFacade requests;
    @Mock EstimateAuthorizationGateway auth;
    @Mock EstimateCalculationSnapshotRepository snapshots;
    @InjectMocks EstimateService estimates;

    final UUID projectId = UUID.randomUUID(), reviewId = UUID.randomUUID(), cardId = UUID.randomUUID(), pm = UUID.randomUUID();
    final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    final Clock clock = Clock.fixed(Instant.parse("2026-12-17T03:00:00Z"), ZoneOffset.UTC);
    String hash;

    private EstimateService prepare(String expensesState) throws Exception {
        var card = new EstimateProjectGateway.RateCardSnapshot(cardId, new BigDecimal("8"), List.of(
                new EstimateProjectGateway.RoleRate(UUID.randomUUID(), UUID.randomUUID(), "BE", "백엔드",
                        new BigDecimal("400000"), new BigDecimal("500000"))));
        when(projects.findRateCardById(projectId, cardId)).thenReturn(Optional.of(card));
        when(projects.findCurrentRateCard(projectId)).thenReturn(Optional.of(card));
        when(requests.getReviewContext(reviewId)).thenReturn(new ReviewContext(reviewId, projectId, UUID.randomUUID()));
        var calculator = new EstimateCalculationService(projects,
                new CalcPolicyProperties("SYNTHETIC", true, new BigDecimal("0.10"), "HALF_UP", null, null, true), clock);
        ReflectionTestUtils.setField(estimates, "calculationService", calculator);
        ReflectionTestUtils.setField(estimates, "calculationSnapshots", snapshots);
        ReflectionTestUtils.setField(estimates, "clock", clock);
        var result = calculator.calculate(new CalculationRequest(cardId.toString(), projectId.toString(),
                List.of(new LineInput("L1", "BE", new BigDecimal("2"), null, null)),
                new AdjustmentsInput(expensesState, null, null, null), null));
        hash = (String) result.snapshot().get("input_hash");
        store(mapper.writeValueAsString(result));
        var spy = spy(estimates);
        doReturn(null).when(spy).getEstimateSummary(any(), any());
        return spy;
    }

    private void store(String payload) {
        when(snapshots.findFirstByReviewVersionIdOrderBySequenceIdDesc(reviewId)).thenReturn(Optional.of(
                EstimateCalculationSnapshot.create(reviewId, hash, payload, pm, OffsetDateTime.now(clock))));
    }

    private static void assertCode(Throwable e, Object code) {
        assertThat(((BusinessException) e).getErrorCode()).isEqualTo(code);
    }

    @Test
    @DisplayName("확정 전에는 차단하고, 확정 기록이 저장되면 최종 검토 검사를 통과한다")
    void confirmUnblocksApproval() throws Exception {
        var service = prepare("CONFIRMED_NONE");
        assertThatThrownBy(() -> service.assertCalculationApprovable(reviewId))
                .satisfies(e -> assertCode(e, EstimateErrorCode.CALCULATION_CONFIRMATION_REQUIRED));

        service.confirmPricing(reviewId, new PricingConfirm(hash, true), pm);

        var saved = ArgumentCaptor.forClass(EstimateCalculationSnapshot.class);
        verify(snapshots).save(saved.capture());
        var ack = mapper.readTree(saved.getValue().getPayload()).path("snapshot").path("policy_acknowledgement");
        assertThat(ack.path("input_hash").asText()).isEqualTo(hash);
        assertThat(ack.path("acknowledged_by").asText()).isEqualTo(pm.toString());
        assertThat(ack.path("policy_status").asText()).isEqualTo("SYNTHETIC");

        store(saved.getValue().getPayload());
        service.assertCalculationApprovable(reviewId);
    }

    @Test
    @DisplayName("금액이 바뀌어 입력 해시가 달라지면 이전 확정은 무효다")
    void changedAmountInvalidatesConfirmation() throws Exception {
        var service = prepare("CONFIRMED_NONE");
        service.confirmPricing(reviewId, new PricingConfirm(hash, true), pm);
        var saved = ArgumentCaptor.forClass(EstimateCalculationSnapshot.class);
        verify(snapshots).save(saved.capture());
        var tree = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(saved.getValue().getPayload());
        ((com.fasterxml.jackson.databind.node.ObjectNode) tree.path("snapshot").path("policy_acknowledgement")).put("input_hash", "old-hash");
        store(mapper.writeValueAsString(tree));
        assertThatThrownBy(() -> service.assertCalculationApprovable(reviewId))
                .satisfies(e -> assertCode(e, EstimateErrorCode.CALCULATION_CONFIRMATION_REQUIRED));
    }

    @Test
    @DisplayName("경비 미입력·확인 미체크·이전 금액·권한 없음은 거절한다")
    void rejectsInvalidConfirmation() throws Exception {
        var service = prepare("NOT_ENTERED");
        assertThatThrownBy(() -> service.confirmPricing(reviewId, new PricingConfirm(hash, true), pm))
                .satisfies(e -> assertCode(e, GlobalErrorCode.INVALID_INPUT));
        assertThatThrownBy(() -> service.confirmPricing(reviewId, new PricingConfirm(hash, false), pm))
                .satisfies(e -> assertCode(e, GlobalErrorCode.INVALID_INPUT));
        assertThatThrownBy(() -> service.confirmPricing(reviewId, new PricingConfirm("stale", true), pm))
                .satisfies(e -> assertCode(e, EstimateErrorCode.REVIEW_SNAPSHOT_STALE));
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(auth).assertCanApprove(pm, projectId);
        assertThatThrownBy(() -> service.confirmPricing(reviewId, new PricingConfirm(hash, true), pm))
                .satisfies(e -> assertCode(e, GlobalErrorCode.FORBIDDEN));
        verify(snapshots, never()).save(any());
    }
}
