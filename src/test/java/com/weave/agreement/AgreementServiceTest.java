package com.weave.agreement;

import static com.weave.agreement.dto.AgreementDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.weave.agreement.domain.*;
import com.weave.agreement.entity.*;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.agreement.repository.*;
import com.weave.agreement.service.AgreementService;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.facade.CommonFacade;
import com.weave.estimate.dto.InternalApprovalView;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.facade.ProjectFacade;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AgreementServiceTest {
    private final ProposalVersionRepository proposals = mock(ProposalVersionRepository.class);
    private final DeliveryRecordRepository deliveries = mock(DeliveryRecordRepository.class);
    private final CustomerResponseRepository responses = mock(CustomerResponseRepository.class);
    private final ResponseEvidenceRepository evidences = mock(ResponseEvidenceRepository.class);
    private final ChangeAgreementRepository agreements = mock(ChangeAgreementRepository.class);
    private final AgreementItemRepository items = mock(AgreementItemRepository.class);
    private final ChangeRequestFacade changeRequests = mock(ChangeRequestFacade.class);
    private final EstimateFacade estimates = mock(EstimateFacade.class);
    private final ProjectFacade projects = mock(ProjectFacade.class);
    private final CommonFacade common = mock(CommonFacade.class);
    private final AiAnalysisFacade ai = mock(AiAnalysisFacade.class);
    private AgreementService service;

    private final UUID actorId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID reviewId = UUID.randomUUID();
    private final UUID proposalId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new AgreementService(proposals, deliveries, responses, evidences, agreements, items,
                changeRequests, estimates, projects, common, ai,
                Clock.fixed(Instant.parse("2026-10-28T00:00:00Z"), ZoneOffset.UTC));
        when(changeRequests.getReviewContext(reviewId))
                .thenReturn(new ReviewContext(reviewId, projectId, UUID.randomUUID()));
    }

    @Test
    void 첫_협의안_버전을_정상_생성한다() {
        when(proposals.findFirstByReviewVersionIdOrderByProposalVersionNoDesc(reviewId))
                .thenReturn(Optional.empty());
        when(proposals.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ProposalResponse response = service.createVersion(new ProposalCreateRequest(
                reviewId, "고객 협의안", new BigDecimal("100.00"), "KRW"), actorId);

        assertEquals(1, response.versionNo());
        assertEquals(ProposalStatus.DRAFT, response.status());
        assertEquals(64, response.contentHash().length());
    }

    @Test
    void 프로젝트_권한이_없으면_협의안을_조회할_수_없다() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(common).assertProjectAccess(actorId, projectId);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.listVersions(reviewId, actorId));

        assertEquals(GlobalErrorCode.FORBIDDEN, exception.getErrorCode());
        verify(proposals, never()).findByReviewVersionIdOrderByProposalVersionNoDesc(any());
    }

    @Test
    void 전달된_협의안은_수정할_수_없다() {
        ProposalVersion proposal = proposal();
        proposal.freeze(OffsetDateTime.now());
        when(proposals.findWithLockByProposalVersionId(proposalId)).thenReturn(Optional.of(proposal));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.updateDraft(
                proposalId, new ProposalUpdateRequest("변경", new BigDecimal("100.00"), "KRW"), actorId));

        assertEquals(AgreementErrorCode.PROPOSAL_ALREADY_DELIVERED, exception.getErrorCode());
        verify(proposals, never()).save(any());
    }

    @Test
    void 수정_가능한_초안이_있으면_새_버전을_만들지_않는다() {
        when(proposals.findFirstByReviewVersionIdOrderByProposalVersionNoDesc(reviewId))
                .thenReturn(Optional.of(proposal()));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.createVersion(
                new ProposalCreateRequest(reviewId, "새 버전", new BigDecimal("100.00"), "KRW"), actorId));

        assertEquals(AgreementErrorCode.PROPOSAL_DRAFT_EXISTS, exception.getErrorCode());
    }

    @Test
    void 승인_응답의_합의_총액과_항목_합계가_다르면_롤백한다() {
        UUID deliveryId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        DeliveryRecord delivery = mock(DeliveryRecord.class);
        when(delivery.getInternalApprovalId()).thenReturn(approvalId);
        when(deliveries.findWithLockByDeliveryRecordId(deliveryId)).thenReturn(Optional.of(delivery));
        when(estimates.get(approvalId)).thenReturn(new InternalApprovalView(approvalId, proposalId, "APPROVED"));
        when(proposals.findById(proposalId)).thenReturn(Optional.of(proposal()));
        when(responses.existsByDeliveryRecordDeliveryRecordIdAndResponseStatus(
                deliveryId, CustomerResponseStatus.APPROVED)).thenReturn(false);
        when(responses.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        FinalAgreementInput agreement = new FinalAgreementInput(projectId, null, null,
                CommercialDecision.PAID, new BigDecimal("100.00"), "KRW", true, true,
                List.of(new AgreementItemInput(UUID.randomUUID(), "범위", new BigDecimal("90.00"), ChargeType.PAID)));
        CustomerResponseCreateRequest request = new CustomerResponseCreateRequest(
                CustomerResponseStatus.APPROVED, "승인", "고객", null, OffsetDateTime.now(), List.of(), agreement);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.recordResponse(deliveryId, request, actorId));

        assertEquals(AgreementErrorCode.AMOUNT_MISMATCH, exception.getErrorCode());
        verify(agreements, never()).save(any());
    }

    @Test
    void 재협의_응답에는_최종합의를_저장할_수_없다() {
        UUID deliveryId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        DeliveryRecord delivery = mock(DeliveryRecord.class);
        when(delivery.getInternalApprovalId()).thenReturn(approvalId);
        when(deliveries.findWithLockByDeliveryRecordId(deliveryId)).thenReturn(Optional.of(delivery));
        when(estimates.get(approvalId)).thenReturn(new InternalApprovalView(approvalId, proposalId, "APPROVED"));
        when(proposals.findById(proposalId)).thenReturn(Optional.of(proposal()));
        FinalAgreementInput agreement = new FinalAgreementInput(projectId, null, null,
                CommercialDecision.PAID, new BigDecimal("100.00"), "KRW", true, true,
                List.of(new AgreementItemInput(UUID.randomUUID(), "범위", new BigDecimal("100.00"), ChargeType.PAID)));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.recordResponse(deliveryId,
                new CustomerResponseCreateRequest(CustomerResponseStatus.RENEGOTIATION_REQUESTED,
                        "재협의", "고객", null, OffsetDateTime.now(), List.of(), agreement), actorId));

        assertEquals(AgreementErrorCode.INVALID_STATUS_TRANSITION, exception.getErrorCode());
    }

    @Test
    void 이미_승인된_전달건에_승인_응답을_중복_등록할_수_없다() {
        UUID deliveryId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        DeliveryRecord delivery = mock(DeliveryRecord.class);
        when(delivery.getInternalApprovalId()).thenReturn(approvalId);
        when(deliveries.findWithLockByDeliveryRecordId(deliveryId)).thenReturn(Optional.of(delivery));
        when(estimates.get(approvalId)).thenReturn(new InternalApprovalView(approvalId, proposalId, "APPROVED"));
        when(proposals.findById(proposalId)).thenReturn(Optional.of(proposal()));
        when(responses.existsByDeliveryRecordDeliveryRecordIdAndResponseStatus(
                deliveryId, CustomerResponseStatus.APPROVED)).thenReturn(true);

        BusinessException exception = assertThrows(BusinessException.class, () -> service.recordResponse(deliveryId,
                new CustomerResponseCreateRequest(CustomerResponseStatus.APPROVED, "승인", "고객", null,
                        OffsetDateTime.now(), List.of(), null), actorId));

        assertEquals(AgreementErrorCode.RESPONSE_DUPLICATE, exception.getErrorCode());
        verify(responses, never()).save(any());
    }

    private ProposalVersion proposal() {
        ProposalVersion proposal = ProposalVersion.create(reviewId, 1, "협의안", new BigDecimal("100.00"),
                "KRW", "a".repeat(64), actorId, OffsetDateTime.now());
        try {
            var field = ProposalVersion.class.getDeclaredField("proposalVersionId");
            field.setAccessible(true);
            field.set(proposal, proposalId);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return proposal;
    }
}
