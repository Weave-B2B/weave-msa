package com.weave.estimate.facade;

import com.weave.estimate.dto.InternalApprovalView;
import com.weave.estimate.entity.InternalApproval;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.estimate.service.EstimateService;
import com.weave.global.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class EstimateFacadeTest {

    @Mock
    private InternalApprovalRepository internalApprovalRepository;
    @Mock
    private EstimateService estimateService;

    @InjectMocks
    private EstimateFacade estimateFacade;

    private final OffsetDateTime now = OffsetDateTime.parse("2026-11-12T10:00:00Z");

    @Test
    @DisplayName("requireApproved: 승인 완료된 결재와 협의안 버전이 일치하면 View를 반환한다")
    void requireApproved_success() {
        UUID approvalId = UUID.randomUUID();
        UUID proposalVersionId = UUID.randomUUID();

        InternalApproval approval = InternalApproval.createApproved(
                proposalVersionId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "승인",
                "hash",
                now
        );

        given(internalApprovalRepository.findById(approvalId)).willReturn(Optional.of(approval));

        InternalApprovalView view = estimateFacade.requireApproved(approvalId, proposalVersionId);

        assertThat(view.approved()).isTrue();
        assertThat(view.proposalVersionId()).isEqualTo(proposalVersionId);
        assertThat(view.status()).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("requireApproved: 결재 정보가 없으면 INTERNAL_APPROVAL_NOT_FOUND 예외를 던진다")
    void requireApproved_notFound() {
        UUID approvalId = UUID.randomUUID();
        UUID proposalVersionId = UUID.randomUUID();

        given(internalApprovalRepository.findById(approvalId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> estimateFacade.requireApproved(approvalId, proposalVersionId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.INTERNAL_APPROVAL_NOT_FOUND));
    }

    @Test
    @DisplayName("requireApproved: 협의안 버전이 일치하지 않으면 PROPOSAL_NOT_MATCHED 예외를 던진다")
    void requireApproved_versionMismatch() {
        UUID approvalId = UUID.randomUUID();
        UUID proposalVersionId = UUID.randomUUID();
        UUID differentProposalId = UUID.randomUUID();

        InternalApproval approval = InternalApproval.createApproved(
                proposalVersionId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "승인",
                "hash",
                now
        );

        given(internalApprovalRepository.findById(approvalId)).willReturn(Optional.of(approval));

        assertThatThrownBy(() -> estimateFacade.requireApproved(approvalId, differentProposalId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.PROPOSAL_NOT_MATCHED));
    }

    @Test
    @DisplayName("requireApproved: 승인 상태가 APPROVED가 아니면 NOT_APPROVED 예외를 던진다")
    void requireApproved_notApprovedStatus() {
        UUID approvalId = UUID.randomUUID();
        UUID proposalVersionId = UUID.randomUUID();

        InternalApproval approval = InternalApproval.create(
                proposalVersionId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "REQUESTED",
                null,
                null,
                now,
                null
        );

        given(internalApprovalRepository.findById(approvalId)).willReturn(Optional.of(approval));

        assertThatThrownBy(() -> estimateFacade.requireApproved(approvalId, proposalVersionId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.NOT_APPROVED));
    }

    @Test
    @DisplayName("findByProposalVersionIds: 전달된 proposalVersionId 목록에 대한 승인 View 목록을 반환한다")
    void findByProposalVersionIds_success() {
        UUID proposalId1 = UUID.randomUUID();
        UUID proposalId2 = UUID.randomUUID();

        InternalApproval a1 = InternalApproval.createApproved(proposalId1, UUID.randomUUID(), UUID.randomUUID(), "승인1", "hash1", now);
        InternalApproval a2 = InternalApproval.createApproved(proposalId2, UUID.randomUUID(), UUID.randomUUID(), "승인2", "hash2", now);

        given(internalApprovalRepository.findByProposalVersionIdIn(List.of(proposalId1, proposalId2)))
                .willReturn(List.of(a1, a2));

        List<InternalApprovalView> views = estimateFacade.findByProposalVersionIds(List.of(proposalId1, proposalId2));

        assertThat(views).hasSize(2);
        assertThat(views).extracting(InternalApprovalView::proposalVersionId).containsExactly(proposalId1, proposalId2);
    }

    @Test
    @DisplayName("syncEstimateLines: EstimateService의 syncEstimateLinesFromAgent3를 위임 호출한다")
    void syncEstimateLines_delegates() {
        UUID reviewVersionId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

        estimateFacade.syncEstimateLines(reviewVersionId, node, actorId);

        org.mockito.Mockito.verify(estimateService).syncEstimateLinesFromAgent3(reviewVersionId, node, actorId);
    }

    @Test
    @DisplayName("createInternalApproval: EstimateService의 createInternalApproval을 위임 호출한다")
    void createInternalApproval_delegates() {
        UUID proposalVersionId = UUID.randomUUID();
        UUID pmId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();

        estimateFacade.createInternalApproval(proposalVersionId, pmId, requesterId, "승인 사유", "hash");

        org.mockito.Mockito.verify(estimateService).createInternalApproval(proposalVersionId, pmId, requesterId, "승인 사유", "hash");
    }

    @Test
    @DisplayName("requireApproved: 문안 해시가 일치하면 통과하고 불일치하면 APPROVAL_CONTENT_MISMATCH 예외를 던진다")
    void requireApproved_contentHashValidation() {
        UUID approvalId = UUID.randomUUID();
        UUID proposalVersionId = UUID.randomUUID();

        InternalApproval approval = InternalApproval.createApproved(
                proposalVersionId, UUID.randomUUID(), UUID.randomUUID(), "승인", "valid-hash", now);
        given(internalApprovalRepository.findById(approvalId)).willReturn(Optional.of(approval));

        // 일치 시 통과
        InternalApprovalView view = estimateFacade.requireApproved(approvalId, proposalVersionId, "valid-hash");
        assertThat(view.approved()).isTrue();

        // 불일치 시 예외
        assertThatThrownBy(() -> estimateFacade.requireApproved(approvalId, proposalVersionId, "tampered-hash"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.APPROVAL_CONTENT_MISMATCH));
    }

    @Test
    @DisplayName("confirmEstimateLines: EstimateService의 confirmEstimateLines를 위임 호출한다")
    void confirmEstimateLines_delegates() {
        UUID reviewVersionId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        estimateFacade.confirmEstimateLines(reviewVersionId, actorId);

        org.mockito.Mockito.verify(estimateService).confirmEstimateLines(reviewVersionId, actorId);
    }
}
