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
import com.fasterxml.jackson.databind.JsonNode;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.ChangeRequestMailReplyRepository;
import com.weave.run.facade.OrchestrationFacade;
import com.weave.mail.service.ChangeRequestMailReplyStore.Reservation;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChangeRequestMailService {

    private static final String UNAPPROVED_DRAFT_NOTICE = "[내부 승인 전 임시 초안 — 금액·조건 확정 전 발송 금지]";

    private final ChangeIdentityGateway identityGateway;
    private final ChangeRequestFacade changeRequestFacade;
    private final GmailDraftFacade gmailDraftFacade;
    private final ChangeRequestMailReplyStore replyStore;
    private final ChangeRequestMailReplyRepository replyRepository;
    private final ProposalMailAttachmentFacade quotationAttachments;
    private final com.weave.agreement.facade.AgreementFacade agreementFacade;
    private final OrchestrationFacade orchestrationFacade;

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
        var attachmentView = quotationAttachments.view(member, projectId, changeRequestId);
        var attachments = quotationAttachments.prepareForDraft(member, projectId, changeRequestId, quotation);
        String effectiveBody = body;
        if (attachmentView.required() && attachments.isEmpty()
                && !effectiveBody.startsWith(UNAPPROVED_DRAFT_NOTICE)) {
            effectiveBody = UNAPPROVED_DRAFT_NOTICE + "\n\n" + effectiveBody;
        }
        String threadId = resolveLatestThreadId(changeRequestId);
        String draftId = attachments.isEmpty()
                ? gmailDraftFacade.createReplyDraft(member.companyMemberId(), to.strip(), subject.strip(), effectiveBody, threadId)
                : gmailDraftFacade.createReplyDraft(member.companyMemberId(), to.strip(), subject.strip(), effectiveBody, threadId, attachments);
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
        return sendReply(member, projectId, changeRequestId, to, subject, body, idempotencyKey, quotation, null);
    }

    public SendResult sendReply(CurrentMember member, UUID projectId, UUID changeRequestId,
            String to, String subject, String body, String idempotencyKey,
            QuotationRef quotation, Collection<String> skippedTodoIds) {
        verifyAccess(member, projectId, changeRequestId, ChangeRequestAction.UPDATE);
        // 연결·권한·토큰 만료 여부를 먼저 확인해 불필요한 발송 이력을 남기지 않는다.
        gmailDraftFacade.requireCompose(member.companyMemberId());
        requireTodosDone(member, projectId, changeRequestId, skippedTodoIds);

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
            try {
                replyStore.recordBody(mailReplyId, body);
            } catch (RuntimeException bodyEx) {
                log.error("메일 발송 후 본문 기록 실패: changeRequestId={}", changeRequestId, bodyEx);
            }
            try {
                // 고객에게 회신했으면 요청을 완료로 둔다 (발송은 이미 끝났으므로 실패해도 발송 결과는 돌려준다)
                changeRequestFacade.closeAfterReply(changeRequestId);
            } catch (RuntimeException closeEx) {
                log.error("메일 발송 후 요청 완료 처리 실패: changeRequestId={}", changeRequestId, closeEx);
            }
            if (quotation != null) {
                try {
                    agreementFacade.recordDelivery(
                            quotation.proposalId(),
                            new com.weave.agreement.dto.AgreementDtos.DeliveryCreateRequest(
                                    quotation.approvalId(),
                                    normalizedTo,
                                    com.weave.agreement.domain.DeliveryChannel.EMAIL,
                                    sentAt,
                                    "고객 회신 메일 발송 (messageId: " + sent.messageId() + ")"
                            ),
                            member.companyMemberId()
                    );
                } catch (RuntimeException deliveryEx) {
                    log.error("메일 발송 후 견적 전달 상태(DeliveryRecord) 자동 기록 실패: proposalId={}, changeRequestId={}",
                            quotation.proposalId(), changeRequestId, deliveryEx);
                }
            }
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

    /**
     * 하나로 합친 답장에서 빠지는 산출물이 없도록, 끝나지 않은 할 일이 있으면 발송을 막는다 (#208).
     * PM이 뺀 할 일은 제외한다. 할 일을 조회하지 못하면(AI 장애) 발송은 막지 않는다: PM이 본문을 직접 확인해 보낸다.
     */
    private void requireTodosDone(CurrentMember member, UUID projectId, UUID changeRequestId,
            Collection<String> skippedTodoIds) {
        List<JsonNode> open;
        try {
            open = orchestrationFacade.openTodos(projectId, changeRequestId, member.companyMemberId());
        } catch (RuntimeException e) {
            log.warn("답장 발송 전 할 일 조회 실패, 확인 없이 진행: changeRequestId={}", changeRequestId, e);
            return;
        }
        Set<String> skipped = skippedTodoIds == null ? Set.of() : Set.copyOf(skippedTodoIds);
        List<String> remaining = open.stream()
                .filter(todo -> !skipped.contains(todo.path("todo_id").asText()))
                .map(todo -> todo.path("title").asText())
                .toList();
        if (!remaining.isEmpty()) {
            throw new BusinessException(MailErrorCode.TODOS_PENDING,
                    "답장 전에 끝나지 않은 할 일이 있습니다: " + String.join(", ", remaining));
        }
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
