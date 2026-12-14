package com.weave.mail.facade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.client.GmailApiClient.SentMessageResult;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.exception.GmailInsufficientScopeException;
import com.weave.mail.exception.GmailTokenRevokedException;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.TokenCipher;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class GmailDraftFacadeReplyTest {

    private final MailConnectionRepository connections = mock(MailConnectionRepository.class);
    private final TokenCipher cipher = mock(TokenCipher.class);
    private final GmailApiClient gmail = mock(GmailApiClient.class);
    private final GmailProperties properties = mock(GmailProperties.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T06:00:00Z"), ZoneOffset.UTC);
    private final GmailDraftFacade facade = new GmailDraftFacade(connections, cipher, gmail, properties, clock);
    private final UUID memberId = UUID.randomUUID();

    private void activeComposeConnection() {
        when(properties.refreshTokenTtlDays()).thenReturn(null);
        var conn = MailConnection.connect(memberId, "pm@weave.test", "enc-token", OffsetDateTime.now(clock));
        conn.upgradeComposePermission("enc-token", OffsetDateTime.now(clock));
        when(connections.findByCompanyMemberId(memberId)).thenReturn(Optional.of(conn));
        when(cipher.decrypt("enc-token")).thenReturn("plain-refresh-token");
    }

    @Test
    void createReplyDraftBuildsMimeWithoutAttachmentsAndPreservesThreadId() throws Exception {
        activeComposeConnection();
        when(gmail.createDraft(eq("plain-refresh-token"), anyString(), eq("thread-123"))).thenReturn("draft-99");

        String draftId = facade.createReplyDraft(memberId, "client@example.com", "Re: 범위 확인", "확인 감사드립니다.", "thread-123");

        assertThat(draftId).isEqualTo("draft-99");
        var rawCaptor = ArgumentCaptor.forClass(String.class);
        verify(gmail).createDraft(eq("plain-refresh-token"), rawCaptor.capture(), eq("thread-123"));
        var msg = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(rawCaptor.getValue())));
        assertThat(msg.getSubject()).isEqualTo("Re: 범위 확인");
        assertThat(msg.getAllRecipients()[0].toString()).isEqualTo("client@example.com");
        assertThat(msg.getFrom()[0].toString()).isEqualTo("pm@weave.test");
    }

    @Test
    void sendReplyCallsGmailSendAndReturnsMetadata() {
        activeComposeConnection();
        when(gmail.sendMessage(eq("plain-refresh-token"), anyString(), isNull()))
                .thenReturn(new SentMessageResult("msg-1", "thread-1"));

        var result = facade.sendReply(memberId, "client@example.com", "안내드립니다", "본문입니다.", null);

        assertThat(result.messageId()).isEqualTo("msg-1");
        assertThat(result.threadId()).isEqualTo("thread-1");
        assertThat(result.fromEmail()).isEqualTo("pm@weave.test");
    }

    @Test
    void sendsOneQuotationPdfAndPreservesThreadAndBody() throws Exception {
        activeComposeConnection();
        when(gmail.sendMessage(eq("plain-refresh-token"), anyString(), eq("thread-quote")))
                .thenReturn(new SentMessageResult("msg-quote", "thread-quote"));
        var pdf = new byte[] {37, 80, 68, 70, 1};
        facade.sendReply(memberId, "client@example.com", "변경견적서 안내", "견적서를 검토해 주세요.", "thread-quote",
                java.util.List.of(new GmailDraftFacade.Attachment("QUO-CR-62.pdf", pdf)));
        var raw = ArgumentCaptor.forClass(String.class);
        verify(gmail).sendMessage(eq("plain-refresh-token"), raw.capture(), eq("thread-quote"));
        var message = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(raw.getValue())));
        var parts = (jakarta.mail.internet.MimeMultipart) message.getContent();
        assertThat(parts.getCount()).isEqualTo(2);
        assertThat(parts.getBodyPart(1).getFileName()).isEqualTo("QUO-CR-62.pdf");
        assertThat(parts.getBodyPart(1).getInputStream().readAllBytes()).isEqualTo(pdf);
    }

    @Test
    void revokedConnectionThrowsConnectionRevoked() {
        when(properties.refreshTokenTtlDays()).thenReturn(null);
        var conn = MailConnection.connect(memberId, "pm@weave.test", "enc-token", OffsetDateTime.now(clock));
        conn.upgradeComposePermission("enc-token", OffsetDateTime.now(clock));
        conn.revoke(OffsetDateTime.now(clock));
        when(connections.findByCompanyMemberId(memberId)).thenReturn(Optional.of(conn));

        assertThatThrownBy(() -> facade.sendReply(memberId, "client@example.com", "제목", "본문", null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(MailErrorCode.CONNECTION_REVOKED);
        verifyNoInteractions(gmail, cipher);
    }

    @Test
    void insufficientScopeFromGoogleMapsToComposeScopeRequired() {
        activeComposeConnection();
        when(gmail.sendMessage(eq("plain-refresh-token"), anyString(), isNull()))
                .thenThrow(new GmailInsufficientScopeException("403", null));

        assertThatThrownBy(() -> facade.sendReply(memberId, "client@example.com", "제목", "본문", null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(MailErrorCode.COMPOSE_SCOPE_REQUIRED);
    }

    @Test
    void revokedTokenFromGoogleMapsToConnectionRevoked() {
        activeComposeConnection();
        when(gmail.sendMessage(eq("plain-refresh-token"), anyString(), isNull()))
                .thenThrow(new GmailTokenRevokedException("invalid_grant"));

        assertThatThrownBy(() -> facade.sendReply(memberId, "client@example.com", "제목", "본문", null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(MailErrorCode.CONNECTION_REVOKED);
    }
}
