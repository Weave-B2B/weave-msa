package com.weave.mail.facade;

import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.dto.MailConnectionView;
import com.weave.mail.exception.GmailApiException;
import com.weave.mail.exception.GmailTokenRevokedException;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.TokenCipher;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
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

    public void requireCompose(UUID memberId) {
        connection(memberId);
    }

    private com.weave.mail.entity.MailConnection connection(UUID memberId) {
        var connection = connections.findByCompanyMemberId(memberId)
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND));
        if (!MailConnectionView.from(connection, OffsetDateTime.now(clock), properties.refreshTokenTtlDays()).canCompose()) {
            throw new BusinessException(MailErrorCode.COMPOSE_SCOPE_REQUIRED);
        }
        return connection;
    }

    public String create(UUID memberId, String to, String subject, String body,
                         String quoteName, byte[] quote, String agreementName, byte[] agreement) {
        var connection = connection(memberId);
        try {
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(connection.getEmailAddress());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body, false);
            helper.addAttachment(quoteName, new ByteArrayResource(quote), "application/pdf");
            helper.addAttachment(agreementName, new ByteArrayResource(agreement), "application/pdf");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            message.writeTo(bytes);
            return gmail.createDraft(cipher.decrypt(connection.getRefreshTokenEnc()),
                    Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray()));
        } catch (GmailTokenRevokedException e) {
            throw new BusinessException(MailErrorCode.CONNECTION_REVOKED);
        } catch (GmailApiException e) {
            throw new BusinessException(MailErrorCode.GMAIL_UNAVAILABLE);
        } catch (java.io.IOException | jakarta.mail.MessagingException e) {
            throw new IllegalStateException("Gmail 초안 구성 실패", e);
        }
    }
}
