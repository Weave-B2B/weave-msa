package com.weave.common.service;

import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkspaceInvitationMailTest {
    @SuppressWarnings("unchecked")
    final ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
    final JavaMailSender sender = mock(JavaMailSender.class);
    final AuthMailService mail = new AuthMailService(provider, "localhost", "weave@example.invalid", "Weave", false);

    @Test void messageContainsWorkspaceRoleAndLoginLinkWithoutAutoAcceptance() throws Exception {
        var message = new MimeMessage(Session.getInstance(new Properties()));
        when(provider.getIfAvailable()).thenReturn(sender);
        when(sender.createMimeMessage()).thenReturn(message);
        mail.sendWorkspaceInvitation("guest@example.invalid", "테스트 회사", "ADMIN", "https://weave.example/?invitation=1#/onboarding-invitation");
        verify(sender).send(message);
        assertEquals("[Weave] 워크스페이스 초대 안내", message.getSubject());
        assertEquals("guest@example.invalid", message.getAllRecipients()[0].toString());
        String body = (String) message.getContent();
        assertTrue(body.contains("테스트 회사"));
        assertTrue(body.contains("관리자"));
        assertTrue(body.contains("https://weave.example/?invitation=1#/onboarding-invitation"));
        assertTrue(body.contains("같은 이메일 주소로 가입"));
        assertTrue(body.contains("직접 수락"));
    }

    @Test void smtpFailureUsesExistingMailErrorCode() {
        when(provider.getIfAvailable()).thenReturn(sender);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("test rejection")).when(sender).send(any(MimeMessage.class));
        assertEquals(CommonErrorCode.MAIL_SEND_FAILED, assertThrows(BusinessException.class,
                () -> mail.sendWorkspaceInvitation("guest@example.invalid", "회사", "MEMBER", "https://weave.example/")).getErrorCode());
    }

    @Test void productionMissingSmtpIsAnErrorInsteadOfFalseSuccess() {
        var unconfigured = new AuthMailService(provider, "", "", "Weave", false);
        assertEquals(CommonErrorCode.MAIL_NOT_CONFIGURED, assertThrows(BusinessException.class,
                () -> unconfigured.sendWorkspaceInvitation("guest@example.invalid", "회사", "MEMBER", "https://weave.example/")).getErrorCode());
        verifyNoInteractions(provider);
    }
}
