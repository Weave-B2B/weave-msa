package com.weave.mail.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.weave.agreement.dto.AgreementDtos.ProposalResponse;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.agreement.service.AgreementService;
import com.weave.agreement.service.ProposalPdfService;
import com.weave.agreement.service.ProposalPdfService.DocumentKind;
import com.weave.changerequest.dto.ChangeRequestDetailResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.dto.EstimateDtos.EstimateLineResponse;
import com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse;
import com.weave.estimate.dto.EstimateDtos.InternalApprovalResponse;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.mail.service.ChangeRequestQuotationAttachmentService.QuotationRef;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChangeRequestQuotationAttachmentServiceTest {
    final ChangeRequestFacade requests = mock(ChangeRequestFacade.class);
    final EstimateFacade estimates = mock(EstimateFacade.class);
    final AgreementService agreements = mock(AgreementService.class);
    final ProposalPdfService pdfs = mock(ProposalPdfService.class);
    final ChangeRequestQuotationAttachmentService service = new ChangeRequestQuotationAttachmentService(requests, estimates, agreements, pdfs);
    final UUID actor = UUID.randomUUID(), project = UUID.randomUUID(), request = UUID.randomUUID(), review = UUID.randomUUID();
    final UUID proposalId = UUID.randomUUID(), approvalId = UUID.randomUUID();
    final CurrentMember member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), actor, CompanyRole.PM);
    final ChangeRequestDetailResponse detail = mock(ChangeRequestDetailResponse.class);
    final EstimateSummaryResponse summary = mock(EstimateSummaryResponse.class);

    @BeforeEach void context() {
        when(requests.getDetailForMember(project, request, actor)).thenReturn(detail);
        when(detail.reviewVersionId()).thenReturn(review);
        when(estimates.getEstimateSummary(review, actor)).thenReturn(summary);
        when(summary.lines()).thenReturn(List.of(mock(EstimateLineResponse.class)));
    }
    QuotationRef approved() {
        var proposal = mock(ProposalResponse.class);
        when(proposal.proposalVersionId()).thenReturn(proposalId);
        when(proposal.contentHash()).thenReturn("current");
        when(agreements.listVersions(review, actor)).thenReturn(List.of(proposal));
        var approval = mock(InternalApprovalResponse.class);
        when(approval.internalApprovalId()).thenReturn(approvalId);
        when(approval.internalApprovalStatus()).thenReturn("APPROVED");
        when(estimates.getInternalApproval(proposalId, actor)).thenReturn(approval);
        when(pdfs.generate(member, proposalId, DocumentKind.QUOTATION, "current", approvalId, true))
                .thenReturn(new ProposalPdfService.Pdf("QUO-CR-62-r1-v2.pdf", new byte[]{1,2,3}));
        return new QuotationRef(proposalId, "current", approvalId);
    }
    @Test void nonEstimatedRequestKeepsNormalReplyWithoutAttachments() {
        when(summary.lines()).thenReturn(List.of());
        assertThat(service.view(member, project, request).required()).isFalse();
        assertThat(service.prepare(member, project, request, null)).isEmpty();
        verifyNoInteractions(agreements, pdfs);
    }
    @Test void estimatedRequestWithoutSavedProposalCannotSendBareEmail() {
        when(agreements.listVersions(review, actor)).thenReturn(List.of());
        assertThat(service.view(member, project, request).blockedReason()).contains("내부 확인");
        assertThatThrownBy(() -> service.prepare(member, project, request, null)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(pdfs);
    }
    @Test void attachesExactlyTheApprovedPdfFromThisRequestsLatestReview() {
        var ref = approved();
        var attachments = service.prepare(member, project, request, ref);
        assertThat(attachments).hasSize(1);
        assertThat(attachments.get(0).fileName()).isEqualTo("QUO-CR-62-r1-v2.pdf");
        assertThat(attachments.get(0).bytes()).containsExactly(1,2,3);
        verify(requests).getDetailForMember(project, request, actor);
    }
    @Test void changedOrOmittedProposalReferenceRequiresReviewAgain() {
        approved();
        for (var ref : List.of(new QuotationRef(proposalId, "old", approvalId),
                new QuotationRef(UUID.randomUUID(), "current", approvalId))) {
            assertThatThrownBy(() -> service.prepare(member, project, request, ref))
                    .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(AgreementErrorCode.PROPOSAL_PDF_STALE));
        }
        assertThatThrownBy(() -> service.prepare(member, project, request, null)).isInstanceOf(BusinessException.class);
    }
    @Test void unapprovedOrStalePdfCannotBeAttached() {
        approved();
        when(pdfs.generate(member, proposalId, DocumentKind.QUOTATION, "current", approvalId, true))
                .thenThrow(new BusinessException(AgreementErrorCode.PROPOSAL_PDF_STALE));
        assertThat(service.view(member, project, request).quotation()).isNull();
        assertThatThrownBy(() -> service.prepare(member, project, request, new QuotationRef(proposalId, "current", approvalId)))
                .isInstanceOf(BusinessException.class);
    }
    @Test void reanalysisBlocksPreviousQuote() {
        when(detail.needsReanalysis()).thenReturn(true);
        assertThat(service.view(member, project, request).blockedReason()).contains("재분석");
        verifyNoInteractions(agreements, pdfs);
    }
}
