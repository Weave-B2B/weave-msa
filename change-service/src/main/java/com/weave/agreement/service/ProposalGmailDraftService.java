package com.weave.agreement.service;

import com.weave.agreement.service.ProposalPdfService.DocumentKind;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.mail.facade.GmailDraftFacade;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProposalGmailDraftService {
    private final ProposalPdfService pdfs;
    private final AgreementService agreements;
    private final GmailDraftFacade gmailDrafts;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public String create(CurrentMember member, UUID proposalId, String contentHash, UUID approvalId,
                         String to, String subject, String body) {
        gmailDrafts.requireCompose(member.companyMemberId());
        var selected = agreements.getProposal(proposalId, member.companyMemberId());
        var versions = agreements.listVersions(selected.reviewVersionId(), member.companyMemberId());
        if (versions.isEmpty() || !proposalId.equals(versions.get(0).proposalVersionId())) {
            throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_STALE);
        }
        // 다운로드와 동일한 접근·승인·최신성 검사를 두 PDF 모두에 적용한다.
        var quote = pdfs.generate(member, proposalId, DocumentKind.QUOTATION, contentHash, approvalId, true);
        var agreement = pdfs.generate(member, proposalId, DocumentKind.AGREEMENT_DRAFT, contentHash, approvalId, true);
        return gmailDrafts.create(member.companyMemberId(), to, subject, body,
                quote.fileName(), quote.bytes(), agreement.fileName(), agreement.bytes());
    }
}
