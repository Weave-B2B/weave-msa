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
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.estimate.dto.InternalApprovalView;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.change.integration.ChangeProjectGateway.AgreementBaselineCommand;
import com.weave.change.integration.ChangeProjectGateway.ProjectMembershipContext;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.facade.ScopeFacade;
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
    private final ChangeProjectGateway projects = mock(ChangeProjectGateway.class);
    private final ChangeIdentityGateway common = mock(ChangeIdentityGateway.class);
    private final AiAnalysisFacade ai = mock(AiAnalysisFacade.class);
    private final ScopeFacade scopes = mock(ScopeFacade.class);
    private AgreementService service;

    private final UUID actorId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID companyId = UUID.randomUUID();
    private final UUID reviewId = UUID.randomUUID();
    private final UUID proposalId = UUID.randomUUID();
    private final UUID baselineId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new AgreementService(proposals, deliveries, responses, evidences, agreements, items,
                changeRequests, estimates, projects, common, ai, scopes,
                Clock.fixed(Instant.parse("2026-10-28T00:00:00Z"), ZoneOffset.UTC));
        UUID changeRequestId = UUID.randomUUID();
        UUID requestItemId = UUID.randomUUID();
        UUID stableItemKey = UUID.randomUUID();
        when(changeRequests.getReviewContext(reviewId))
                .thenReturn(new ReviewContext(reviewId, projectId, baselineId, OffsetDateTime.now(),
                        changeRequestId, 1, true));
        when(projects.findMembershipContext(projectId))
                .thenReturn(Optional.of(new ProjectMembershipContext(projectId, companyId)));
        when(changeRequests.getReviewItems(reviewId)).thenReturn(new ReviewItemsResponse(
                reviewId, changeRequestId, projectId, baselineId, List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, stableItemKey, "변경 항목",
                        "CHANGE", null, null, null, "CUSTOMER"))));
        when(scopes.getConfirmedJudgments(reviewId)).thenReturn(List.of(new ConfirmedJudgmentView(
                requestItemId, stableItemKey, UUID.randomUUID(), ScopeStatus.OUT_OF_SCOPE,
                "계약 범위 밖", null, OffsetDateTime.now())));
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
        verify(common).recordAudit(argThat(audit -> audit.companyId().equals(companyId)
                && audit.projectId().equals(projectId)
                && audit.targetType().equals("PROPOSAL_VERSION")
                && audit.action().equals("CREATED")
                && audit.after().get("contentHash").equals(response.contentHash())));
    }

    @Test
    void 비대상_constraint와_미판단_question이_함께_있어도_협의안을_생성한다() {
        UUID changeRequestId = UUID.randomUUID();
        UUID fnItemId = UUID.randomUUID();
        UUID constraintItemId = UUID.randomUUID();
        UUID questionItemId = UUID.randomUUID();
        UUID fnKey = UUID.randomUUID();
        UUID constraintKey = UUID.randomUUID();
        UUID questionKey = UUID.randomUUID();

        when(changeRequests.getReviewItems(reviewId)).thenReturn(new ReviewItemsResponse(
                reviewId, changeRequestId, projectId, baselineId, List.of(),
                List.of(
                        new ReviewItemsResponse.Item(fnItemId, fnKey, "관리자 승인 기능 추가", "function", null, null, null, "CUSTOMER"),
                        new ReviewItemsResponse.Item(constraintItemId, constraintKey, "관리자 웹 화면 1개", "constraint", null, null, null, "CUSTOMER"),
                        new ReviewItemsResponse.Item(questionItemId, questionKey, "견적 요청", "question", null, null, null, "CUSTOMER")
                )));
        when(scopes.getConfirmedJudgments(reviewId)).thenReturn(List.of(
                new ConfirmedJudgmentView(fnItemId, fnKey, UUID.randomUUID(), ScopeStatus.OUT_OF_SCOPE, "범위 밖", null, OffsetDateTime.now()),
                new ConfirmedJudgmentView(constraintItemId, constraintKey, null, null, null, null, null),
                new ConfirmedJudgmentView(questionItemId, questionKey, null, null, null, null, null)
        ));
        when(proposals.findFirstByReviewVersionIdOrderByProposalVersionNoDesc(reviewId)).thenReturn(Optional.empty());
        when(proposals.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ProposalResponse response = service.createVersion(new ProposalCreateRequest(
                reviewId, "고객 협의안", new BigDecimal("100.00"), "KRW"), actorId);

        assertEquals(1, response.versionNo());
        assertEquals(ProposalStatus.DRAFT, response.status());
    }

    @Test
    void 조건_항목은_PM_범위_판단_없이도_협의안을_만들_수_있다() {
        var review = changeRequests.getReviewItems(reviewId);
        var condition = new ReviewItemsResponse.Item(UUID.randomUUID(), UUID.randomUUID(), "테스트 환경 제공",
                "constraint", null, null, null, "CUSTOMER");
        when(changeRequests.getReviewItems(reviewId)).thenReturn(new ReviewItemsResponse(
                review.reviewVersionId(), review.changeRequestId(), review.projectId(), review.baselineId(),
                review.sources(), List.of(review.items().getFirst(), condition)));
        when(proposals.findFirstByReviewVersionIdOrderByProposalVersionNoDesc(reviewId)).thenReturn(Optional.empty());
        when(proposals.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.createVersion(new ProposalCreateRequest(
                reviewId, "고객 협의안", new BigDecimal("100.00"), "KRW"), actorId);
        assertEquals(ProposalStatus.DRAFT, response.status());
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
        var prior = proposal();
        when(proposals.findFirstByReviewVersionIdOrderByProposalVersionNoDesc(reviewId)).thenReturn(Optional.of(prior));
        when(proposals.findWithLockByProposalVersionId(prior.getProposalVersionId())).thenReturn(Optional.of(prior));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.createVersion(
                new ProposalCreateRequest(reviewId, "새 버전", new BigDecimal("100.00"), "KRW"), actorId));

        assertEquals(AgreementErrorCode.PROPOSAL_DRAFT_EXISTS, exception.getErrorCode());
    }

    @Test
    void 승인된_견적은_보존하고_새_버전을_만든다() {
        var prior = proposal();
        when(proposals.findFirstByReviewVersionIdOrderByProposalVersionNoDesc(reviewId)).thenReturn(Optional.of(prior));
        when(proposals.findWithLockByProposalVersionId(prior.getProposalVersionId())).thenReturn(Optional.of(prior));
        when(estimates.hasApprovedContent(prior.getProposalVersionId(), prior.getProposalContentHash())).thenReturn(true);
        when(proposals.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var created = service.createVersion(new ProposalCreateRequest(reviewId, "새 버전", new BigDecimal("100.00"), "KRW"), actorId);
        assertEquals(prior.getProposalVersionNo() + 1, created.versionNo());
        verify(estimates, never()).invalidateProposalApproval(any());
    }

    @Test
    void 동결되지_않은_검토_버전으로_협의안을_만들_수_없다() {
        when(changeRequests.getReviewContext(reviewId))
                .thenReturn(new ReviewContext(reviewId, projectId, UUID.randomUUID(), null));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.createVersion(
                new ProposalCreateRequest(reviewId, "협의안", new BigDecimal("100.00"), "KRW"), actorId));

        assertEquals(AgreementErrorCode.REVIEW_NOT_FROZEN, exception.getErrorCode());
        verify(proposals, never()).save(any());
    }

    @Test
    void 최신_검토_버전이_아니면_협의안을_만들_수_없다() {
        var items = changeRequests.getReviewItems(reviewId);
        when(changeRequests.getReviewContext(reviewId)).thenReturn(new ReviewContext(
                reviewId, projectId, baselineId, OffsetDateTime.now(), items.changeRequestId(), 1, false));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.createVersion(
                new ProposalCreateRequest(reviewId, "협의안", new BigDecimal("100.00"), "KRW"), actorId));

        assertEquals(AgreementErrorCode.REVIEW_NOT_CURRENT, exception.getErrorCode());
        verify(proposals, never()).save(any());
    }

    @Test
    void PM_판단보류_항목이_있으면_AI_협의안도_요청할_수_없다() {
        var item = changeRequests.getReviewItems(reviewId).items().getFirst();
        when(scopes.getConfirmedJudgments(reviewId)).thenReturn(List.of(new ConfirmedJudgmentView(
                item.requestItemId(), item.stableItemKey(), UUID.randomUUID(), ScopeStatus.UNCLEAR,
                "근거 부족", null, OffsetDateTime.now())));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.requestAiDraft(new AiDraftRequest(reviewId, "a".repeat(64)), actorId));

        assertEquals(AgreementErrorCode.SCOPE_JUDGMENT_UNCLEAR, exception.getErrorCode());
        verifyNoInteractions(ai);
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

        UUID requestItemId = changeRequests.getReviewItems(reviewId).items().getFirst().requestItemId();
        FinalAgreementInput agreement = new FinalAgreementInput(projectId, null, null,
                CommercialDecision.PAID, new BigDecimal("100.00"), "KRW", true, true,
                List.of(new AgreementItemInput(requestItemId, "범위",
                        new BigDecimal("90.00"), ChargeType.PAID)));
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

    @Test
    void 최종합의_문서가_있으면_A를_통해_새_기준선을_생성한다() {
        UUID deliveryId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        UUID documentVersionId = UUID.randomUUID();
        UUID requestItemId = changeRequests.getReviewItems(reviewId).items().getFirst().requestItemId();
        DeliveryRecord delivery = mock(DeliveryRecord.class);
        when(delivery.getInternalApprovalId()).thenReturn(approvalId);
        when(deliveries.findWithLockByDeliveryRecordId(deliveryId)).thenReturn(Optional.of(delivery));
        when(estimates.get(approvalId)).thenReturn(new InternalApprovalView(approvalId, proposalId, "APPROVED"));
        when(proposals.findById(proposalId)).thenReturn(Optional.of(proposal()));
        when(responses.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(agreements.save(any())).thenAnswer(invocation -> {
            ChangeAgreement agreement = invocation.getArgument(0);
            var field = ChangeAgreement.class.getDeclaredField("changeAgreementId");
            field.setAccessible(true);
            field.set(agreement, UUID.randomUUID());
            return agreement;
        });
        when(items.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        FinalAgreementInput agreement = new FinalAgreementInput(projectId, documentVersionId, baselineId,
                CommercialDecision.PAID, new BigDecimal("100.00"), "KRW", true, true,
                List.of(new AgreementItemInput(requestItemId, "추가 범위",
                        new BigDecimal("100.00"), ChargeType.PAID)));

        service.recordResponse(deliveryId, new CustomerResponseCreateRequest(
                CustomerResponseStatus.APPROVED, "승인", "고객", null,
                OffsetDateTime.parse("2026-10-30T09:00:00+09:00"), List.of(), agreement), actorId);

        verify(projects).createBaselineFromAgreement(argThat(command ->
                command.projectId().equals(projectId)
                        && command.previousBaselineId().equals(baselineId)
                        && command.agreementDocumentVersionId().equals(documentVersionId)
                        && command.requestedBy().equals(actorId)));
        verify(common).recordAudit(argThat(audit -> audit.targetType().equals("CHANGE_AGREEMENT")
                && audit.action().equals("FINALIZED")
                && audit.after().get("agreedAmount").equals(new BigDecimal("100.00"))));
        verify(common).recordAudit(argThat(audit -> audit.targetType().equals("CUSTOMER_RESPONSE")
                && audit.action().equals("RECORDED")
                && audit.after().get("status").equals("APPROVED")));
    }

    @Test
    void 다른_검토버전에서_이미_합의된_논리항목은_다시_확정할_수_없다() {
        UUID deliveryId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        UUID requestItemId = changeRequests.getReviewItems(reviewId).items().getFirst().requestItemId();
        DeliveryRecord delivery = mock(DeliveryRecord.class);
        when(delivery.getInternalApprovalId()).thenReturn(approvalId);
        when(deliveries.findWithLockByDeliveryRecordId(deliveryId)).thenReturn(Optional.of(delivery));
        when(estimates.get(approvalId)).thenReturn(new InternalApprovalView(approvalId, proposalId, "APPROVED"));
        when(proposals.findById(proposalId)).thenReturn(Optional.of(proposal()));
        when(responses.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(items.existsByStableItemKeyIn(any())).thenReturn(true);
        FinalAgreementInput agreement = new FinalAgreementInput(projectId, null, baselineId,
                CommercialDecision.PAID, new BigDecimal("100.00"), "KRW", true, true,
                List.of(new AgreementItemInput(requestItemId, "이미 합의된 범위",
                        new BigDecimal("100.00"), ChargeType.PAID)));

        BusinessException exception = assertThrows(BusinessException.class, () ->
                service.recordResponse(deliveryId, new CustomerResponseCreateRequest(
                        CustomerResponseStatus.APPROVED, "중복 승인", "고객", null,
                        OffsetDateTime.now(), List.of(), agreement), actorId));

        assertEquals(AgreementErrorCode.ITEM_ALREADY_FINALIZED, exception.getErrorCode());
        verify(agreements, never()).save(any());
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
    @Test
    void 협의안_문안을_수정하면_기존_내부승인을_무효화한다() {
        ProposalVersion proposal = proposal();
        when(proposals.findWithLockByProposalVersionId(proposalId)).thenReturn(Optional.of(proposal));
        var changed = service.updateDraft(proposalId,
                new ProposalUpdateRequest("새 고객 문안", proposal.getProposedAmount(), proposal.getProposalCurrency()), actorId);
        verify(estimates).invalidateProposalApproval(proposalId);
        assertEquals("새 고객 문안", changed.proposalText());
    }

    @Test
    void 전달된_협의안은_재승인용으로_잠글_수_없다() {
        ProposalVersion proposal = proposal();
        proposal.freeze(OffsetDateTime.now());
        when(proposals.findWithLockByProposalVersionId(proposalId)).thenReturn(Optional.of(proposal));
        BusinessException error = assertThrows(BusinessException.class, () -> service.getForApproval(proposalId, actorId));
        assertEquals(AgreementErrorCode.PROPOSAL_ALREADY_DELIVERED, error.getErrorCode());
    }

}
