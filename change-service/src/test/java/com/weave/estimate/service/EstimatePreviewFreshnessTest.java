package com.weave.estimate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.dto.CalculationDtos.*;
import com.weave.estimate.entity.EstimateCalculationSnapshot;
import com.weave.estimate.repository.EstimateCalculationSnapshotRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.estimate.integration.EstimateProjectGateway;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EstimatePreviewFreshnessTest {
    @Mock EstimateProjectGateway projects;
    @Mock ChangeRequestFacade requests;
    @Mock EstimateCalculationSnapshotRepository snapshots;
    @InjectMocks EstimateService estimates;

    final UUID projectId = UUID.randomUUID();
    final UUID reviewId = UUID.randomUUID();
    final UUID cardId = UUID.randomUUID();
    final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    final Clock clock = Clock.fixed(Instant.parse("2026-11-17T03:00:00Z"), ZoneOffset.UTC);
    EstimateCalculationService calculator;
    EstimateProjectGateway.RateCardSnapshot card;
    ObjectNode pricing;

    @BeforeEach
    void setUp() throws Exception {
        card = new EstimateProjectGateway.RateCardSnapshot(cardId, new BigDecimal("8"), List.of(
                new EstimateProjectGateway.RoleRate(UUID.randomUUID(), UUID.randomUUID(), "BE", "백엔드",
                        new BigDecimal("400000"), new BigDecimal("500000"))));
        when(projects.findRateCardById(projectId, cardId)).thenReturn(Optional.of(card));
        when(projects.findCurrentRateCard(projectId)).thenReturn(Optional.of(card));
        when(requests.getReviewContext(reviewId)).thenReturn(new ReviewContext(reviewId, projectId, UUID.randomUUID()));
        calculator = calculator("CONFIRMED");
        ReflectionTestUtils.setField(estimates, "calculationService", calculator);
        ReflectionTestUtils.setField(estimates, "calculationSnapshots", snapshots);
        // 원가를 모르는 별도 항목으로 잠정 견적을 만든다(정책 상태·경비 미입력은 잠정 사유가 아니다).
        var result = calculator.calculate(new CalculationRequest(cardId.toString(), projectId.toString(),
                List.of(new LineInput("L1", "BE", new BigDecimal("2"), null, null)), new com.weave.estimate.dto.CalculationDtos.AdjustmentsInput("CONFIRMED_NONE", null, List.of(new com.weave.estimate.dto.CalculationDtos.SeparateItemInput("별도 항목", new BigDecimal("100000"), null)), null), null));
        pricing = mapper.valueToTree(result.pricing());
        result.snapshot().forEach((key, value) -> pricing.set(key, mapper.valueToTree(value)));
        var stored = EstimateCalculationSnapshot.create(reviewId, pricing.path("input_hash").asText(),
                mapper.writeValueAsString(result), UUID.randomUUID(), OffsetDateTime.now(clock));
        when(snapshots.findFirstByReviewVersionIdOrderBySequenceIdDesc(reviewId)).thenReturn(Optional.of(stored));
    }

    @Test
    @DisplayName("최신 잠정 견적은 미리보기 허용하되 최종 승인 조건은 그대로 유지한다")
    void permitsCurrentProvisionalPreviewWithoutWeakeningApproval() {
        assertThat(pricing.path("provisional").asBoolean()).isTrue();
        assertThat(estimates.isCalculationCurrent(reviewId, pricing)).isTrue();
        assertThatThrownBy(() -> calculator.assertCurrent(pricing))
                .isInstanceOfSatisfying(BusinessException.class, failure ->
                        assertThat(failure.getErrorCode()).isEqualTo(
                                com.weave.estimate.exception.EstimateErrorCode.CALCULATION_CONFIRMATION_REQUIRED));
    }

    @Test
    @DisplayName("입력 해시가 같아도 계산 정책이 변경됐으면 미리보기를 차단한다")
    void rejectsChangedPolicyWithSameInputHash() {
        ReflectionTestUtils.setField(estimates, "calculationService", calculator("SYNTHETIC"));
        assertThat(estimates.isCalculationCurrent(reviewId, pricing)).isFalse();
    }

    @Test
    @DisplayName("새 단가표가 적용되어도 저장된 이전 견적을 미리볼 수 있다")
    void preservesPreviewAfterCurrentRateCardChanges() {
        var current = new EstimateProjectGateway.RateCardSnapshot(UUID.randomUUID(), card.hoursPerMd(), card.roleRates());
        when(projects.findCurrentRateCard(projectId)).thenReturn(Optional.of(current));
        assertThat(estimates.isCalculationCurrent(reviewId, pricing)).isTrue();
    }

    @Test
    void rejectsRemovedRateCard() {
        when(projects.findRateCardById(projectId, cardId)).thenReturn(Optional.empty());
        assertThat(estimates.isCalculationCurrent(reviewId, pricing)).isFalse();
    }

    @Test
    @DisplayName("해시 문자열만 재사용한 금액 변조도 공식 입력으로 복원해 검출한다")
    void rejectsTamperedDirectCost() {
        pricing.put("direct_cost", 1);
        assertThat(estimates.isCalculationCurrent(reviewId, pricing)).isFalse();
    }

    @Test
    void rejectsUnstoredOrReplacedSnapshot() {
        pricing.put("input_hash", "old");
        assertThat(estimates.isCalculationCurrent(reviewId, pricing)).isFalse();
        when(snapshots.findFirstByReviewVersionIdOrderBySequenceIdDesc(reviewId)).thenReturn(Optional.empty());
        assertThat(estimates.isCalculationCurrent(reviewId, pricing)).isFalse();
    }

    @Test
    void rejectsUnreadableStoredSnapshot() {
        var corrupt = EstimateCalculationSnapshot.create(reviewId, "hash", "{}", UUID.randomUUID(), OffsetDateTime.now(clock));
        // A valid JSON document without the authoritative metadata is not an official snapshot.
        when(snapshots.findFirstByReviewVersionIdOrderBySequenceIdDesc(reviewId)).thenReturn(Optional.of(corrupt));
        assertThat(estimates.isCalculationCurrent(reviewId, pricing)).isFalse();
    }

    @Test
    void doesNotHideUnrelatedAuthorizationOrInfrastructureErrors() {
        var failed = mock(EstimateCalculationService.class);
        when(failed.restore(any(), any())).thenThrow(new BusinessException(GlobalErrorCode.FORBIDDEN));
        ReflectionTestUtils.setField(estimates, "calculationService", failed);
        assertThatThrownBy(() -> estimates.isCalculationCurrent(reviewId, pricing)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(GlobalErrorCode.FORBIDDEN));
    }

    private EstimateCalculationService calculator(String status) {
        return new EstimateCalculationService(projects,
                new CalcPolicyProperties(status, true, new BigDecimal("0.10"), "HALF_UP", null, null, true), clock);
    }
}
