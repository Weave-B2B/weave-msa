package com.weave.mail.facade;

import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.client.GmailApiClient.SentMessageResult;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.dto.MailConnectionView;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.exception.GmailApiException;
import com.weave.mail.exception.GmailInsufficientScopeException;
import com.weave.mail.exception.GmailTokenRevokedException;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.TokenCipher;
import jakarta.mail.Session;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class GmailDraftFacade {
    private final MailConnectionRepository connections;
    private final TokenCipher cipher;
    private final GmailApiClient gmail;
    private final GmailProperties properties;
    private final Clock clock;

    public record Attachment(String fileName, byte[] bytes) {}

    public void requireCompose(UUID memberId) {
        connection(memberId);
    }

    private MailConnection connection(UUID memberId) {
        var connection = connections.findByCompanyMemberId(memberId)
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND));
        OffsetDateTime now = OffsetDateTime.now(clock);
        var view = MailConnectionView.from(connection, now, properties.refreshTokenTtlDays());
        if (!connection.isActive() || (view.tokenExpiresAt() != null && !view.tokenExpiresAt().isAfter(now))) {
            throw new BusinessException(MailErrorCode.CONNECTION_REVOKED);
        }
        if (!view.canCompose()) {
            throw new BusinessException(MailErrorCode.COMPOSE_SCOPE_REQUIRED);
        }
        return connection;
    }

    public String create(UUID memberId, String to, String subject, String body,
                         String quoteName, byte[] quote) {
        var connection = connection(memberId);
        String raw = buildRawMessage(connection.getEmailAddress(), to, subject, body,
                List.of(new Attachment(quoteName, quote)));
        return executeGmailCall(() -> gmail.createDraft(cipher.decrypt(connection.getRefreshTokenEnc()), raw));
    }

    /** 견적·합의서 첨부 없이 일반 회신 초안을 Gmail 임시보관함에 저장한다. */
    public String createReplyDraft(UUID memberId, String to, String subject, String body, String threadId) {
        return createReplyDraft(memberId, to, subject, body, threadId, List.of());
    }

    public String createReplyDraft(UUID memberId, String to, String subject, String body, String threadId, List<Attachment> attachments) {
        var connection = connection(memberId);
        String raw = buildRawMessage(connection.getEmailAddress(), to, subject, body, attachments);
        return executeGmailCall(() -> gmail.createDraft(cipher.decrypt(connection.getRefreshTokenEnc()), raw, threadId));
    }

    public ReplySendResult sendReply(UUID memberId, String to, String subject, String body, String threadId) {
        return sendReply(memberId, to, subject, body, threadId, List.of());
    }

    public ReplySendResult sendReply(UUID memberId, String to, String subject, String body, String threadId, List<Attachment> attachments) {
        var connection = connection(memberId);
        String raw = buildRawMessage(connection.getEmailAddress(), to, subject, body, attachments);
        SentMessageResult sent = executeGmailCall(() ->
                gmail.sendMessage(cipher.decrypt(connection.getRefreshTokenEnc()), raw, threadId));
        return new ReplySendResult(sent.messageId(), sent.threadId(), connection.getEmailAddress());
    }

    public record ReplySendResult(String messageId, String threadId, String fromEmail) {}

    private <T> T executeGmailCall(java.util.function.Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (GmailInsufficientScopeException e) {
            throw new BusinessException(MailErrorCode.COMPOSE_SCOPE_REQUIRED);
        } catch (GmailTokenRevokedException e) {
            throw new BusinessException(MailErrorCode.CONNECTION_REVOKED);
        } catch (GmailApiException e) {
            throw new BusinessException(MailErrorCode.GMAIL_UNAVAILABLE);
        }
    }

    private String buildRawMessage(String from, String to, String subject, String body, List<Attachment> attachments) {
        try {
            InternetAddress validatedTo = new InternetAddress(to == null ? "" : to.strip(), true);
            validatedTo.validate();
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
            MimeMessageHelper helper = new MimeMessageHelper(message, !attachments.isEmpty(), "UTF-8");
            helper.setFrom(from);
            helper.setTo(validatedTo.getAddress());
            helper.setSubject(subject);
            helper.setText(body, false);
            for (Attachment attachment : attachments) {
                helper.addAttachment(attachment.fileName(), new ByteArrayResource(attachment.bytes()), "application/pdf");
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            message.writeTo(bytes);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
        } catch (AddressException e) {
            throw new BusinessException(MailErrorCode.INVALID_RECIPIENT);
        } catch (java.io.IOException | jakarta.mail.MessagingException e) {
            throw new IllegalStateException("Gmail 메시지 구성 실패", e);
        }
    }
}
