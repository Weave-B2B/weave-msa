package com.weave.mail.service;

import com.weave.agreement.facade.ProposalMailAttachmentFacade;
import com.weave.agreement.dto.ProposalMailAttachmentDtos.AttachmentView;
import com.weave.agreement.dto.ProposalMailAttachmentDtos.QuotationRef;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.mail.entity.ChangeRequestMailReply;
import com.weave.mail.entity.ChangeRequestMailReply.Status;
import com.weave.mail.facade.GmailDraftFacade;
import com.weave.mail.repository.ChangeRequestMailReplyRepository;
import com.weave.mail.service.ChangeRequestMailReplyStore.Reservation;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChangeRequestMailService {

    private final ChangeIdentityGateway identityGateway;
    private final ChangeRequestFacade changeRequestFacade;
    private final GmailDraftFacade gmailDraftFacade;
    private final ChangeRequestMailReplyStore replyStore;
    private final ChangeRequestMailReplyRepository replyRepository;
    private final ProposalMailAttachmentFacade quotationAttachments;

    public record DraftResult(String draftId, String threadId) {}

    public record SendResult(
            String messageId,
            String threadId,
            String fromEmail,
            String to,
            OffsetDateTime sentAt,
            boolean alreadySent
    ) {}

    public record ReplyHistoryItem(
            UUID mailReplyId,
            String fromEmail,
            String recipientEmail,
            String subject,
            String gmailMessageId,
            String gmailThreadId,
            OffsetDateTime sentAt
    ) {}

    public DraftResult createDraft(
            CurrentMember member,
            UUID projectId,
            UUID changeRequestId,
            String to,
            String subject,
            String body
    ) {
        return createDraft(member, projectId, changeRequestId, to, subject, body, null);
    }

    public DraftResult createDraft(CurrentMember member, UUID projectId, UUID changeRequestId,
            String to, String subject, String body, QuotationRef quotation) {
        verifyAccess(member, projectId, changeRequestId, ChangeRequestAction.UPDATE);
        var attachments = quotationAttachments.prepare(member, projectId, changeRequestId, quotation);
        String threadId = resolveLatestThreadId(changeRequestId);
        String draftId = attachments.isEmpty()
                ? gmailDraftFacade.createReplyDraft(member.companyMemberId(), to.strip(), subject.strip(), body, threadId)
                : gmailDraftFacade.createReplyDraft(member.companyMemberId(), to.strip(), subject.strip(), body, threadId, attachments);
        return new DraftResult(draftId, threadId);
    }

    public SendResult sendReply(
            CurrentMember member,
            UUID projectId,
            UUID changeRequestId,
            String to,
            String subject,
            String body,
            String idempotencyKey
    ) {
        return sendReply(member, projectId, changeRequestId, to, subject, body, idempotencyKey, null);
    }

    public SendResult sendReply(CurrentMember member, UUID projectId, UUID changeRequestId,
            String to, String subject, String body, String idempotencyKey,
            QuotationRef quotation) {
        verifyAccess(member, projectId, changeRequestId, ChangeRequestAction.UPDATE);
        // 연결·권한·토큰 만료 여부를 먼저 확인해 불필요한 발송 이력을 남기지 않는다.
        gmailDraftFacade.requireCompose(member.companyMemberId());

        String normalizedTo = to.strip();
        String normalizedSubject = subject.strip();
        String normalizedKey = idempotencyKey.strip();

        Reservation reservation = replyStore.reserve(
                projectId,
                changeRequestId,
                member.companyMemberId(),
                normalizedKey,
                normalizedTo,
                normalizedSubject
        );

        if (reservation instanceof Reservation.AlreadySent alreadySent) {
            ChangeRequestMailReply existing = alreadySent.reply();
            return new SendResult(
                    existing.getGmailMessageId(),
                    existing.getGmailThreadId(),
                    existing.getFromEmail(),
                    existing.getRecipientEmail(),
                    existing.getSentAt(),
                    true
            );
        }

        UUID mailReplyId = ((Reservation.Reserved) reservation).mailReplyId();
        String threadId = resolveLatestThreadId(changeRequestId);
        try {
            var attachments = quotationAttachments.prepare(member, projectId, changeRequestId, quotation);
            var sent = attachments.isEmpty()
                    ? gmailDraftFacade.sendReply(member.companyMemberId(), normalizedTo, normalizedSubject, body, threadId)
                    : gmailDraftFacade.sendReply(member.companyMemberId(), normalizedTo, normalizedSubject, body, threadId, attachments);
            OffsetDateTime sentAt = replyStore.markSent(
                    mailReplyId, sent.fromEmail(), sent.messageId(), sent.threadId());
            return new SendResult(
                    sent.messageId(),
                    sent.threadId(),
                    sent.fromEmail(),
                    normalizedTo,
                    sentAt,
                    false
            );
        } catch (BusinessException e) {
            replyStore.markFailed(mailReplyId, e.getErrorCode().getCode());
            throw e;
        } catch (RuntimeException e) {
            replyStore.markFailed(mailReplyId, "INTERNAL_ERROR");
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<ReplyHistoryItem> listSentReplies(CurrentMember member, UUID projectId, UUID changeRequestId) {
        verifyAccess(member, projectId, changeRequestId, ChangeRequestAction.READ);
        return replyRepository.findAllByChangeRequestIdAndStatusOrderBySentAtDesc(changeRequestId, Status.SENT)
                .stream()
                .map(r -> new ReplyHistoryItem(
                        r.getMailReplyId(),
                        r.getFromEmail(),
                        r.getRecipientEmail(),
                        r.getSubject(),
                        r.getGmailMessageId(),
                        r.getGmailThreadId(),
                        r.getSentAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public AttachmentView attachment(CurrentMember member, UUID projectId, UUID changeRequestId) {
        verifyAccess(member, projectId, changeRequestId, ChangeRequestAction.READ);
        return quotationAttachments.view(member, projectId, changeRequestId);
    }

    private void verifyAccess(CurrentMember member, UUID projectId, UUID changeRequestId, ChangeRequestAction action) {
        if (member == null || member.companyMemberId() == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        identityGateway.assertChangeRequestPermission(member.companyMemberId(), projectId, action);
        changeRequestFacade.assertActiveInProject(projectId, changeRequestId);
    }

    private String resolveLatestThreadId(UUID changeRequestId) {
        return changeRequestFacade.findLatestMailThreadId(changeRequestId);
    }
}
