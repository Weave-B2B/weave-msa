package com.weave.agreement.service;

import com.weave.agreement.service.AgreementService;
import com.weave.agreement.service.ProposalPdfService;
import com.weave.agreement.service.ProposalPdfService.DocumentKind;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.mail.facade.GmailDraftFacade.Attachment;
import com.weave.agreement.dto.ProposalMailAttachmentDtos.QuotationRef;
import com.weave.agreement.dto.ProposalMailAttachmentDtos.AttachmentView;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 메일 화면에서 확인한 최신 견적 버전만 첨부한다. 클라이언트 파일은 받지 않는다. */
@Service
@RequiredArgsConstructor
public class ChangeRequestQuotationAttachmentService {
    private final ChangeRequestFacade requests;
    private final EstimateFacade estimates;
    private final AgreementService agreements;
    private final ProposalPdfService pdfs;


    @Transactional(readOnly = true)
    public AttachmentView view(CurrentMember member, UUID projectId, UUID requestId) {
        var request = requests.getDetailForMember(projectId, requestId, member.companyMemberId());
        if (request.reviewVersionId() == null) return new AttachmentView(false, null, null, null);
        var summary = estimates.getEstimateSummary(request.reviewVersionId(), member.companyMemberId());
        if (summary.lines().isEmpty()) return new AttachmentView(false, null, null, null);
        if (Boolean.TRUE.equals(request.needsReanalysis())) {
            return new AttachmentView(true, null, null, "변경요청 재분석 및 최신 견적서 확인이 필요합니다.");
        }
        var versions = agreements.listVersions(request.reviewVersionId(), member.companyMemberId());
        if (versions.isEmpty()) return new AttachmentView(true, null, null, "변경견적서의 내부 확인(승인)을 완료해 주세요.");
        var proposal = versions.get(0);
        try {
            var approval = estimates.getInternalApproval(proposal.proposalVersionId(), member.companyMemberId());
            if (!"APPROVED".equals(approval.internalApprovalStatus())) {
                return new AttachmentView(true, null, null, "최신 변경견적서의 내부 확인(승인)을 완료해 주세요.");
            }
            var ref = new QuotationRef(proposal.proposalVersionId(), proposal.contentHash(), approval.internalApprovalId());
            var pdf = pdfs.generate(member, ref.proposalId(), DocumentKind.QUOTATION, ref.contentHash(), ref.approvalId(), true);
            return new AttachmentView(true, ref, pdf.fileName(), null);
        } catch (BusinessException e) {
            return new AttachmentView(true, null, null, e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<Attachment> prepare(CurrentMember member, UUID projectId, UUID requestId, QuotationRef expected) {
        var current = view(member, projectId, requestId);
        if (!current.required()) {
            if (expected != null) throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_STALE);
            return List.of();
        }
        if (current.blockedReason() != null || current.quotation() == null) {
            throw new BusinessException(AgreementErrorCode.APPROVAL_REQUIRED,
                    current.blockedReason() == null ? "최신 변경견적서를 확인해 주세요." : current.blockedReason());
        }
        if (!Objects.equals(expected, current.quotation())) {
            throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_STALE);
        }
        var pdf = pdfs.generate(member, expected.proposalId(), DocumentKind.QUOTATION,
                expected.contentHash(), expected.approvalId(), true);
        return List.of(new Attachment(pdf.fileName(), pdf.bytes()));
    }

    /**
     * Gmail 임시저장용 첨부 준비:
     * 내부 승인 완료 시에는 승인된 견적서 PDF를 첨부하고, 미승인 상태에서는 PDF 첨부 없이 본문만 임시저장하도록 빈 목록을 반환한다.
     */
    @Transactional(readOnly = true)
    public List<Attachment> prepareForDraft(CurrentMember member, UUID projectId, UUID requestId, QuotationRef expected) {
        var current = view(member, projectId, requestId);
        if (!current.required() || current.blockedReason() != null || current.quotation() == null) {
            return List.of();
        }
        QuotationRef target = expected != null ? expected : current.quotation();
        if (!Objects.equals(target, current.quotation())) {
            throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_STALE);
        }
        var pdf = pdfs.generate(member, target.proposalId(), DocumentKind.QUOTATION,
                target.contentHash(), target.approvalId(), true);
        return List.of(new Attachment(pdf.fileName(), pdf.bytes()));
    }
}
