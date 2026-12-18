package com.weave.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.agreement.dto.AgreementDtos.DeliveryCreateRequest;
import com.weave.agreement.dto.ProposalMailAttachmentDtos.AttachmentView;
import com.weave.agreement.dto.ProposalMailAttachmentDtos.QuotationRef;
import com.weave.agreement.domain.DeliveryChannel;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.agreement.facade.ProposalMailAttachmentFacade;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.mail.entity.ChangeRequestMailReply;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.facade.GmailDraftFacade;
import com.weave.mail.facade.GmailDraftFacade.ReplySendResult;
import com.weave.mail.repository.ChangeRequestMailReplyRepository;
import com.weave.mail.service.ChangeRequestMailReplyStore.Reservation;
import com.weave.run.facade.OrchestrationFacade;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChangeRequestMailServiceTest {

    private final ChangeIdentityGateway identityGateway = mock(ChangeIdentityGateway.class);
    private final ChangeRequestFacade changeRequestFacade = mock(ChangeRequestFacade.class);
    private final GmailDraftFacade gmailDraftFacade = mock(GmailDraftFacade.class);
    private final ChangeRequestMailReplyStore replyStore = mock(ChangeRequestMailReplyStore.class);
    private final ChangeRequestMailReplyRepository replyRepository = mock(ChangeRequestMailReplyRepository.class);

    private final ProposalMailAttachmentFacade attachments = mock(ProposalMailAttachmentFacade.class);
    private final AgreementFacade agreementFacade = mock(AgreementFacade.class);
    private final OrchestrationFacade orchestrationFacade = mock(OrchestrationFacade.class);

    private final ChangeRequestMailService service = new ChangeRequestMailService(
            identityGateway,
            changeRequestFacade,
            gmailDraftFacade,
            replyStore,
            replyRepository,
            attachments,
            agreementFacade,
            orchestrationFacade
    );

    private final UUID companyId = UUID.randomUUID();
    private final UUID memberId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID changeRequestId = UUID.randomUUID();
    private final CurrentMember member = new CurrentMember(UUID.randomUUID(), companyId, memberId, CompanyRole.PM);

    @Test
    void sendReplySucceedsAndRecordsSentStatus() {
        when(changeRequestFacade.findLatestMailThreadId(changeRequestId)).thenReturn("thread-abc");

        UUID replyId = UUID.randomUUID();
        when(replyStore.reserve(projectId, changeRequestId, memberId, "key-1", "client@example.com", "회신 제목"))
                .thenReturn(new Reservation.Reserved(replyId));
        when(gmailDraftFacade.sendReply(memberId, "client@example.com", "회신 제목", "회신 본문", "thread-abc"))
                .thenReturn(new ReplySendResult("msg-100", "thread-abc", "pm@weave.test"));
        OffsetDateTime sentAt = OffsetDateTime.now();
        when(replyStore.markSent(replyId, "pm@weave.test", "msg-100", "thread-abc")).thenReturn(sentAt);

        var result = service.sendReply(member, projectId, changeRequestId,
                " client@example.com ", " 회신 제목 ", "회신 본문", "key-1");

        verify(identityGateway).assertChangeRequestPermission(memberId, projectId, ChangeRequestAction.UPDATE);
        verify(gmailDraftFacade).requireCompose(memberId);
        assertThat(result.messageId()).isEqualTo("msg-100");
        assertThat(result.threadId()).isEqualTo("thread-abc");
        assertThat(result.fromEmail()).isEqualTo("pm@weave.test");
        assertThat(result.alreadySent()).isFalse();
        assertThat(result.sentAt()).isEqualTo(sentAt);
    }

    @Test
    void openTodosBlockSendingUnlessPmSkippedThem() throws Exception {
        JsonNode todo = new ObjectMapper().readTree(
                "{\"todo_id\": \"pm_reply:C-1\", \"title\": \"R1 일정 회신\", \"status\": \"pending\"}");
        when(orchestrationFacade.openTodos(projectId, changeRequestId, memberId)).thenReturn(List.of(todo));

        assertThatThrownBy(() -> service.sendReply(member, projectId, changeRequestId,
                "client@example.com", "제목", "본문", "key-todo"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("R1 일정 회신")
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(MailErrorCode.TODOS_PENDING);
        verify(replyStore, never()).reserve(any(), any(), any(), any(), any(), any());

        UUID replyId = UUID.randomUUID();
        when(replyStore.reserve(projectId, changeRequestId, memberId, "key-todo", "client@example.com", "제목"))
                .thenReturn(new Reservation.Reserved(replyId));
        when(gmailDraftFacade.sendReply(memberId, "client@example.com", "제목", "본문", null))
                .thenReturn(new ReplySendResult("msg-1", "thread-1", "pm@weave.test"));
        var result = service.sendReply(member, projectId, changeRequestId,
                "client@example.com", "제목", "본문", "key-todo", null, Set.of("pm_reply:C-1"));
        assertThat(result.messageId()).isEqualTo("msg-1");
    }

    @Test
    void todoLookupFailureDoesNotBlockSending() {
        when(orchestrationFacade.openTodos(projectId, changeRequestId, memberId))
                .thenThrow(new IllegalStateException("AI 장애"));
        when(replyStore.reserve(projectId, changeRequestId, memberId, "key-ai", "client@example.com", "제목"))
                .thenReturn(new Reservation.Reserved(UUID.randomUUID()));
        when(gmailDraftFacade.sendReply(memberId, "client@example.com", "제목", "본문", null))
                .thenReturn(new ReplySendResult("msg-2", "thread-2", "pm@weave.test"));

        assertThat(service.sendReply(member, projectId, changeRequestId,
                "client@example.com", "제목", "본문", "key-ai").messageId()).isEqualTo("msg-2");
    }

    @Test
    void duplicateIdempotencyKeyReturnsAlreadySentWithoutCallingGmail() {
        var existing = ChangeRequestMailReply.startSending(
                projectId, changeRequestId, memberId, "key-dup", "client@example.com", "제목", OffsetDateTime.now());
        OffsetDateTime sentAt = OffsetDateTime.now();
        existing.markSent("pm@weave.test", "msg-prev", "thread-prev", sentAt);
        when(replyStore.reserve(projectId, changeRequestId, memberId, "key-dup", "client@example.com", "제목"))
                .thenReturn(new Reservation.AlreadySent(existing));

        var result = service.sendReply(member, projectId, changeRequestId,
                "client@example.com", "제목", "본문", "key-dup");

        assertThat(result.alreadySent()).isTrue();
        assertThat(result.messageId()).isEqualTo("msg-prev");
        verify(gmailDraftFacade, never()).sendReply(any(), any(), any(), any(), any());
    }

    @Test
    void gmailFailureMarksReplyFailedAndRethrows() {
        when(changeRequestFacade.findLatestMailThreadId(changeRequestId)).thenReturn(null);
        UUID replyId = UUID.randomUUID();
        when(replyStore.reserve(projectId, changeRequestId, memberId, "key-fail", "client@example.com", "제목"))
                .thenReturn(new Reservation.Reserved(replyId));
        when(gmailDraftFacade.sendReply(eq(memberId), eq("client@example.com"), eq("제목"), eq("본문"), eq(null)))
                .thenThrow(new BusinessException(MailErrorCode.GMAIL_UNAVAILABLE));

        assertThatThrownBy(() -> service.sendReply(member, projectId, changeRequestId,
                "client@example.com", "제목", "본문", "key-fail"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(MailErrorCode.GMAIL_UNAVAILABLE);

        verify(replyStore).markFailed(replyId, "MAIL_GMAIL_UNAVAILABLE");
    }

    @Test
    void estimatedReplyForwardsValidatedQuotationToGmail() {
        var ref = new QuotationRef(UUID.randomUUID(), "hash", UUID.randomUUID());
        var pdfs = java.util.List.of(new GmailDraftFacade.Attachment("quote.pdf", new byte[]{1}));
        when(attachments.prepare(member, projectId, changeRequestId, ref)).thenReturn(pdfs);
        UUID replyId = UUID.randomUUID();
        when(replyStore.reserve(projectId, changeRequestId, memberId, "quote", "client@example.com", "제목"))
                .thenReturn(new Reservation.Reserved(replyId));
        when(gmailDraftFacade.sendReply(memberId, "client@example.com", "제목", "본문", null, pdfs))
                .thenReturn(new ReplySendResult("msg", null, "sender@example.com"));
        when(replyStore.markSent(replyId, "sender@example.com", "msg", null)).thenReturn(OffsetDateTime.now());
        service.sendReply(member, projectId, changeRequestId, "client@example.com", "제목", "본문", "quote", ref);
        verify(gmailDraftFacade).sendReply(memberId, "client@example.com", "제목", "본문", null, pdfs);
        verify(gmailDraftFacade, never()).sendReply(any(), any(), any(), any(), any());
        verify(agreementFacade).recordDelivery(eq(ref.proposalId()), any(DeliveryCreateRequest.class), eq(memberId));
    }

    @Test
    void attachmentValidationFailureNeverCallsGmail() {
        when(replyStore.reserve(projectId, changeRequestId, memberId, "blocked", "client@example.com", "제목"))
                .thenReturn(new Reservation.Reserved(UUID.randomUUID()));
        when(attachments.prepare(member, projectId, changeRequestId, null))
                .thenThrow(new BusinessException(com.weave.agreement.exception.AgreementErrorCode.APPROVAL_REQUIRED));
        assertThatThrownBy(() -> service.sendReply(member, projectId, changeRequestId,
                "client@example.com", "제목", "본문", "blocked")).isInstanceOf(BusinessException.class);
        verify(gmailDraftFacade, never()).sendReply(any(), any(), any(), any(), any());
        verify(gmailDraftFacade, never()).sendReply(any(), any(), any(), any(), any(), any());
    }

    @Test
    void createDraftUsesLatestExternalThreadId() {
        when(attachments.view(member, projectId, changeRequestId)).thenReturn(new AttachmentView(false, null, null, null));
        when(changeRequestFacade.findLatestMailThreadId(changeRequestId)).thenReturn("thread-draft");
        when(gmailDraftFacade.createReplyDraft(memberId, "client@example.com", "제목", "본문", "thread-draft"))
                .thenReturn("draft-55");

        var result = service.createDraft(member, projectId, changeRequestId,
                "client@example.com", "제목", "본문");

        assertThat(result.draftId()).isEqualTo("draft-55");
        assertThat(result.threadId()).isEqualTo("thread-draft");
    }

    @Test
    void createDraftPrependsNoticeAndSkipsPdfWhenQuotationIsUnapproved() {
        when(attachments.view(member, projectId, changeRequestId))
                .thenReturn(new AttachmentView(true, null, null, "최신 변경견적서의 내부 승인을 완료해 주세요."));
        when(attachments.prepareForDraft(member, projectId, changeRequestId, null)).thenReturn(java.util.List.of());
        when(changeRequestFacade.findLatestMailThreadId(changeRequestId)).thenReturn("thread-draft");
        String expectedBody = "[내부 승인 전 임시 초안 — 금액·조건 확정 전 발송 금지]\n\n견적 본문";
        when(gmailDraftFacade.createReplyDraft(memberId, "client@example.com", "제목", expectedBody, "thread-draft"))
                .thenReturn("draft-unapproved");

        var result = service.createDraft(member, projectId, changeRequestId,
                "client@example.com", "제목", "견적 본문");

        assertThat(result.draftId()).isEqualTo("draft-unapproved");
        verify(gmailDraftFacade).createReplyDraft(memberId, "client@example.com", "제목", expectedBody, "thread-draft");
        verify(gmailDraftFacade, never()).createReplyDraft(any(), any(), any(), any(), any(), any());
    }
}
