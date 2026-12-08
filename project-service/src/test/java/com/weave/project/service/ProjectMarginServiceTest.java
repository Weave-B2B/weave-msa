package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.project.integration.ProjectMarginGateway;







import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.ProjectMarginDtos.*;
import com.weave.project.entity.Project;
import com.weave.project.entity.ProjectMarginBasis;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.repository.ProjectMarginBasisRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
class ProjectMarginServiceTest {
    @Mock ProjectAccessChecker access;
    @Mock com.weave.project.integration.ProjectIdentityGateway permissions;
    @Mock ProjectMarginBasisRepository bases;
    @Mock ProjectMarginGateway agreements;
    @Mock ProjectMarginGateway requests;
    @Mock ProjectMarginGateway estimates;
    @Mock ProjectMarginGateway orchestration;
    ProjectMarginService service;

    final UUID projectId = UUID.randomUUID();
    final UUID requestId = UUID.randomUUID();
    final UUID reviewId = UUID.randomUUID();
    final UUID newItemId = UUID.randomUUID();
    final UUID newStableKey = UUID.randomUUID();
    final CurrentMember member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.PM);
    Project project;
    ProjectMarginGateway.ReviewDetail review;
    ProjectMarginGateway.EstimateSummary summary;
    ObjectNode pricing;

    @BeforeEach
    void setUp() {
        service = new ProjectMarginService(access, permissions, bases, agreements, requests, estimates, orchestration);
        project = mock(Project.class);
        when(project.getContractType()).thenReturn(ContractType.FIXED_PRICE);
        when(project.getProjectCurrency()).thenReturn("KRW");
        when(access.getProject(projectId, member)).thenReturn(project);
        var basis = ProjectMarginBasis.create(projectId, "KRW", LocalDate.of(2026, 11, 1),
                new BigDecimal("10000000"), new BigDecimal("7200000"), List.of(), member.companyMemberId(), OffsetDateTime.now());
        ReflectionTestUtils.setField(basis, "revision", 1L);
        when(bases.findFirstByProjectIdOrderByRevisionDesc(projectId)).thenReturn(Optional.of(basis));
        when(agreements.listFinalizedAmounts(projectId)).thenReturn(List.of());
        when(requests.getCurrentReviewItems(requestId)).thenReturn(new ProjectMarginGateway.CurrentReviewItems(requestId, projectId, reviewId, List.of(newItemId)));
        when(requests.isCurrentEstimateReview(requestId, reviewId)).thenReturn(true);
        review = mock(ProjectMarginGateway.ReviewDetail.class);
        doReturn(List.of(item(newItemId, newStableKey, "feature_add"))).when(review).items();
        when(requests.getReviewDetail(projectId, requestId, reviewId)).thenReturn(review);
        summary = mock(ProjectMarginGateway.EstimateSummary.class);
        when(summary.currency()).thenReturn("KRW");
        when(summary.supplyAmount()).thenReturn(new BigDecimal("1000000"));
        doReturn(List.of(line(newItemId, List.of(newItemId)))).when(summary).lines();
        pricing = new ObjectMapper().createObjectNode().put("rate_card_id", UUID.randomUUID().toString())
                .put("input_hash", "current").put("direct_cost", 800000).put("provisional", false);
        pricing.putObject("inputs").put("project_id", projectId.toString());
        when(summary.pricing()).thenReturn(pricing);
        when(estimates.getEstimateSummary(reviewId, member.companyMemberId())).thenReturn(summary);
        when(estimates.isCalculationCurrent(reviewId, pricing)).thenReturn(true);
    }

    @Test void projectBudgetDoesNotRequireAChangeRequest() {
        var result = service.budget(projectId, member);
        assertThat(result.status()).isEqualTo(Status.READY);
        assertThat(result.beforeRatio()).isEqualByComparingTo("0.28");
        verifyNoInteractions(requests, estimates, orchestration);
    }
    @Test void projectBudgetMissingBasisIsUnknownRatherThanZero() {
        when(bases.findFirstByProjectIdOrderByRevisionDesc(projectId)).thenReturn(Optional.empty());
        var result = service.budget(projectId, member);
        assertThat(result.status()).isEqualTo(Status.BASIS_REQUIRED);
        assertThat(result.beforeRatio()).isNull();
    }
    @Test void projectBudgetRetainsExistingPermissionChecks() {
        doThrow(new com.weave.global.exception.BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN))
            .when(permissions).assertChangeRequestPermission(member.companyMemberId(), projectId, "ANALYZE");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.budget(projectId, member))
            .isInstanceOf(com.weave.global.exception.BusinessException.class);
        verifyNoInteractions(bases);
    }

    @Test
    @DisplayName("프로젝트 28%에 건별 20% 견적을 반영하면 단순 평균이 아닌 27.2727%를 반환한다")
    void computesWeightedProjectMarginWithoutWritingContract() {
        var result = preview(false);
        assertThat(result.status()).isEqualTo(Status.READY);
        assertThat(result.beforeRatio()).isEqualByComparingTo("0.28");
        assertThat(result.afterRatio()).isEqualByComparingTo("0.27272727");
        assertThat(result.deltaPercentagePoints()).isEqualByComparingTo("-0.7273");
        verify(bases, never()).save(any());
        verify(agreements).hasFinalizedItems(List.of(newStableKey));
    }

    @Test
    @DisplayName("요청에 기합의 항목이 있어도 실제 견적이 신규 항목만 포함하면 정상 계산한다")
    void ignoresUnquotedFinalizedItems() {
        var oldKey = UUID.randomUUID();
        doReturn(List.of(item(UUID.randomUUID(), oldKey, "feature_add"), item(newItemId, newStableKey, "feature_add"))).when(review).items();
        when(agreements.hasFinalizedItems(anyList())).thenAnswer(i -> ((java.util.Collection<?>) i.getArgument(0)).contains(oldKey));
        assertThat(preview(false).status()).isEqualTo(Status.READY);
        verify(agreements).hasFinalizedItems(List.of(newStableKey));
    }

    @Test
    @DisplayName("실제 견적 대상이 이미 합의됐으면 순증분 확인 여부와 관계없이 다시 합산하지 않는다")
    void preventsDoubleCountingQuotedFinalizedItem() {
        when(agreements.hasFinalizedItems(List.of(newStableKey))).thenReturn(true);
        var result = preview(true);
        assertThat(result.status()).isEqualTo(Status.ALREADY_INCLUDED);
        assertThat(result.afterRatio()).isNull();
    }

    @Test
    @DisplayName("공유 작업의 대표 항목 외 연결 항목도 기합의 여부를 검사한다")
    void checksAllSharedWorkItemIds() {
        var oldId = UUID.randomUUID();
        var oldKey = UUID.randomUUID();
        doReturn(List.of(item(newItemId, newStableKey, "feature_add"), item(oldId, oldKey, "feature_add"))).when(review).items();
        doReturn(List.of(line(newItemId, List.of(newItemId, oldId)))).when(summary).lines();
        when(agreements.hasFinalizedItems(anyList())).thenAnswer(i -> ((java.util.Collection<?>) i.getArgument(0)).contains(oldKey));
        assertThat(preview(false).status()).isEqualTo(Status.ALREADY_INCLUDED);
        verify(agreements).hasFinalizedItems(List.of(newStableKey, oldKey));
    }

    @Test
    @DisplayName("현재 검토 버전에 없는 공유 항목은 확인 버튼으로 우회할 수 없다")
    void rejectsForeignOrRetiredSharedItem() {
        doReturn(List.of(line(newItemId, List.of(newItemId, UUID.randomUUID())))).when(summary).lines();
        assertThat(preview(true).status()).isEqualTo(Status.ESTIMATE_STALE);
        verify(agreements, never()).hasFinalizedItems(anyList());
    }

    @Test
    @DisplayName("화면이 과거 해시를 다시 보내도 요청이 재분석 대상이면 변경 후 마진을 반환하지 않는다")
    void rejectsOutdatedRequest() {
        when(requests.isCurrentEstimateReview(requestId, reviewId)).thenReturn(false);
        var result = preview(true);
        assertThat(result.status()).isEqualTo(Status.ESTIMATE_STALE);
        assertThat(result.beforeRatio()).isEqualByComparingTo("0.28");
        assertThat(result.afterRatio()).isNull();
        verifyNoInteractions(estimates);
    }

    @Test
    @DisplayName("총괄이 실행 중이거나 결과를 무효화했으면 기존 계산 해시가 같아도 차단한다")
    void rejectsInvalidatedSupervisorResult() {
        when(orchestration.hasInvalidatedImpact(requestId)).thenReturn(true);
        assertThat(preview(false).status()).isEqualTo(Status.ESTIMATE_STALE);
        verifyNoInteractions(estimates);
    }

    @Test
    @DisplayName("같은 해시라도 공식 스냅샷·정책·단가표 검증을 통과해야 한다")
    void rejectsOutdatedOfficialCalculation() {
        when(estimates.isCalculationCurrent(reviewId, pricing)).thenReturn(false);
        assertThat(preview(true).status()).isEqualTo(Status.ESTIMATE_STALE);
        verify(estimates).isCalculationCurrent(reviewId, pricing);
    }

    @Test
    void rejectsDifferentHash() {
        assertThat(service.preview(projectId, requestId, member, "old", false).status()).isEqualTo(Status.ESTIMATE_STALE);
    }

    @Test
    @DisplayName("잠정 견적도 현재 정책으로 계산됐으면 잠정 표시로 미리보기 가능하다")
    void preservesProvisionalPreview() {
        pricing.put("provisional", true);
        var result = preview(false);
        assertThat(result.status()).isEqualTo(Status.PROVISIONAL);
        assertThat(result.afterRatio()).isEqualByComparingTo("0.27272727");
    }

    @Test
    void requiresNetChangeConfirmationForModification() {
        doReturn(List.of(item(newItemId, newStableKey, "feature_modify"))).when(review).items();
        assertThat(preview(false).status()).isEqualTo(Status.NET_CHANGE_CONFIRMATION_REQUIRED);
        assertThat(preview(true).status()).isEqualTo(Status.READY);
    }

    @Test
    void refusesToInventMissingDirectCost() {
        pricing.remove("direct_cost");
        var result = preview(false);
        assertThat(result.status()).isEqualTo(Status.COST_REQUIRED);
        assertThat(result.afterRatio()).isNull();
    }

    @Test
    void finalAgreementInvalidatesBaselineUntilUpdated() {
        when(agreements.listFinalizedAmounts(projectId)).thenReturn(List.of(new ProjectMarginGateway.FinalizedAgreementAmount(
                UUID.randomUUID(), new BigDecimal("1000000"), "KRW", OffsetDateTime.now())));
        assertThat(preview(false).status()).isEqualTo(Status.BASIS_STALE);
        verifyNoInteractions(estimates);
    }

    private Preview preview(boolean confirm) {
        return service.preview(projectId, requestId, member, "current", confirm);
    }

    private ProjectMarginGateway.ReviewDetail.Item item(UUID id, UUID stable, String kind) {
        var item = mock(ProjectMarginGateway.ReviewDetail.Item.class);
        when(item.requestItemId()).thenReturn(id);
        when(item.stableItemKey()).thenReturn(stable);
        when(item.changeKind()).thenReturn(kind);
        return item;
    }

    private ProjectMarginGateway.EstimateLine line(UUID id, List<UUID> ids) {
        var line = mock(ProjectMarginGateway.EstimateLine.class);
        when(line.requestItemId()).thenReturn(id);
        when(line.itemIds()).thenReturn(ids);
        return line;
    }
}
