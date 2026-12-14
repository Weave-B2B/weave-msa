package com.weave.agreement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.agreement.dto.AgreementDtos.ProposalResponse;
import com.weave.agreement.dto.AgreementDtos.RegistrationDetails;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.agreement.service.AgreementService;
import com.weave.agreement.service.ProposalPdfRenderer;
import com.weave.agreement.service.ProposalPdfService;
import com.weave.agreement.service.ProposalPdfService.DocumentKind;
import com.weave.changerequest.dto.ChangeRequestDetailResponse;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.dto.EstimateDtos.EstimateLineResponse;
import com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse;
import com.weave.estimate.dto.EstimateDtos.InternalApprovalResponse;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.change.integration.ChangeProjectGateway;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ProposalPdfServiceTest {
    private final UUID projectId = UUID.randomUUID(), proposalId = UUID.randomUUID(), reviewId = UUID.randomUUID();
    private final UUID requestId = UUID.randomUUID(), actor = UUID.randomUUID(), approvalId = UUID.randomUUID();
    private final CurrentMember member = new CurrentMember(null, UUID.randomUUID(), actor, CompanyRole.PM);
    private final OffsetDateTime date = OffsetDateTime.parse("2026-12-01T10:00:00+09:00");
    private final AgreementService agreements = mock(AgreementService.class);
    private final ChangeRequestFacade requests = mock(ChangeRequestFacade.class);
    private final EstimateFacade estimates = mock(EstimateFacade.class);
    private final ChangeProjectGateway projects = mock(ChangeProjectGateway.class);
    private final ProposalPdfRenderer renderer = mock(ProposalPdfRenderer.class);
    private final ProposalPdfService service = new ProposalPdfService(agreements, requests, estimates, projects, renderer);

    @BeforeEach
    void savedProposalAndEstimate() {
        var proposal = mock(ProposalResponse.class);
        when(proposal.reviewVersionId()).thenReturn(reviewId);
        when(proposal.contentHash()).thenReturn("content");
        when(proposal.calculationSnapshotHash()).thenReturn("estimate");
        when(proposal.proposedAmount()).thenReturn(BigDecimal.valueOf(400_000));
        when(proposal.currency()).thenReturn("KRW");
        when(proposal.createdAt()).thenReturn(date);
        when(proposal.versionNo()).thenReturn(1);
        when(proposal.proposalText()).thenReturn("검토된 범위와 협의 조건");
        when(proposal.registrationDetails()).thenReturn(new RegistrationDetails("변경 견적서", "고객 담당자", LocalDate.of(2026, 12, 31), "2영업일"));
        when(agreements.getProposal(proposalId, actor)).thenReturn(proposal);
        when(requests.getReviewContext(reviewId)).thenReturn(new ReviewContext(reviewId, projectId, null, date, requestId, 1, true));
        var summary = mock(EstimateSummaryResponse.class);
        var pricing = new ObjectMapper().createObjectNode().put("input_hash", "estimate").put("hours_per_md", "8");
        when(summary.pricing()).thenReturn(pricing);
        when(summary.currency()).thenReturn("KRW");
        when(summary.supplyAmount()).thenReturn(BigDecimal.valueOf(400_000));
        when(summary.vat()).thenReturn(BigDecimal.valueOf(40_000));
        when(summary.grandTotal()).thenReturn(BigDecimal.valueOf(440_000));
        var publicLine = mock(EstimateLineResponse.class);
        when(publicLine.task()).thenReturn("표시 과업");
        when(publicLine.estimatedMd()).thenReturn(BigDecimal.ONE);
        when(publicLine.sellingRateSnapshot()).thenReturn(BigDecimal.valueOf(400_000));
        when(publicLine.sellingAmount()).thenReturn(BigDecimal.valueOf(400_000));
        when(publicLine.billable()).thenReturn(true);
        var internalLine = mock(EstimateLineResponse.class);
        when(internalLine.billable()).thenReturn(false);
        when(summary.lines()).thenReturn(List.of(publicLine, internalLine));
        when(estimates.getEstimateSummary(reviewId, actor)).thenReturn(summary);
        when(estimates.isCalculationCurrent(reviewId, pricing)).thenReturn(true);
        var request = mock(ChangeRequestDetailResponse.class);
        when(request.crNumber()).thenReturn("CR-42");
        when(requests.getDetailForMember(projectId, requestId, actor)).thenReturn(request);
        when(projects.getProjectLabels(List.of(projectId))).thenReturn(Map.of(projectId,
                new ChangeProjectGateway.ProjectLabel(projectId, "TripBranch", "고객사")));
    }

    @Test
    void draftUsesOfficialAmountsAndBillableRowsOnly() {
        var result = service.generate(member, proposalId, DocumentKind.QUOTATION, "content", null, false);
        assertThat(result.fileName()).isEqualTo("QUO-CR-42-r1-v1.pdf");
        var doc = ArgumentCaptor.forClass(ProposalPdfRenderer.Document.class);
        verify(renderer).render(doc.capture());
        assertThat(doc.getValue().title()).isEqualTo("변경 견적서");
        assertThat(doc.getValue().internallyApproved()).isFalse();
        assertThat(doc.getValue().body()).isEqualTo("검토된 범위와 협의 조건");
        assertThat(doc.getValue().lines()).extracting(ProposalPdfRenderer.Line::task).containsExactly("표시 과업");
        assertThat(doc.getValue().total()).isEqualTo("440,000원");
    }

    @Test
    void rejectsDownloadWithoutApprovalAndStaleVersion() {
        assertThatThrownBy(() -> service.generate(member, proposalId, DocumentKind.QUOTATION, "content", null, true))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(AgreementErrorCode.APPROVAL_REQUIRED));
        assertThatThrownBy(() -> service.generate(member, proposalId, DocumentKind.QUOTATION, "old", null, false))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(AgreementErrorCode.PROPOSAL_PDF_STALE));
        verifyNoInteractions(renderer);
    }

    @Test
    void onlyMatchingApprovalCanDownload() {
        var approval = mock(InternalApprovalResponse.class);
        when(approval.internalApprovalId()).thenReturn(approvalId);
        when(approval.internalApprovalStatus()).thenReturn("APPROVED");
        when(approval.approvedContentHash()).thenReturn("old", "content");
        when(estimates.getInternalApproval(proposalId, actor)).thenReturn(approval);
        assertThatThrownBy(() -> service.generate(member, proposalId, DocumentKind.QUOTATION, "content", approvalId, true))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(AgreementErrorCode.APPROVAL_REQUIRED));
        service.generate(member, proposalId, DocumentKind.QUOTATION, "content", approvalId, true);
        verify(renderer).render(argThat(doc -> doc.internallyApproved()));
    }
}

