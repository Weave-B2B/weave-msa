package com.weave.agreement.facade;

import com.weave.agreement.dto.ProposalMailAttachmentDtos.AttachmentView;
import com.weave.agreement.dto.ProposalMailAttachmentDtos.QuotationRef;
import com.weave.agreement.service.ChangeRequestQuotationAttachmentService;
import com.weave.global.auth.CurrentMember;
import com.weave.mail.facade.GmailDraftFacade.Attachment;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 메일 모듈이 현재 변경견적서를 조회·첨부할 때 사용하는 공개 진입점. */
@Component
@RequiredArgsConstructor
public class ProposalMailAttachmentFacade {
    private final ChangeRequestQuotationAttachmentService attachments;

    public AttachmentView view(CurrentMember member, UUID projectId, UUID requestId) {
        return attachments.view(member, projectId, requestId);
    }

    public List<Attachment> prepare(CurrentMember member, UUID projectId, UUID requestId, QuotationRef expected) {
        return attachments.prepare(member, projectId, requestId, expected);
    }

    public List<Attachment> prepareForDraft(CurrentMember member, UUID projectId, UUID requestId, QuotationRef expected) {
        return attachments.prepareForDraft(member, projectId, requestId, expected);
    }
}
