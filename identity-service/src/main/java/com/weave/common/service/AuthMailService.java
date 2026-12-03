package com.weave.common.service;

import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 인증번호·비밀번호 재설정 메일 발송 (SMTP, dev는 Gmail).
 * SMTP 설정(MAIL_HOST)이 없으면: local 프로필은 메일 대신 로그에 남기고, 그 밖의 환경은 503으로 실패한다.
 */
@Service
public class AuthMailService {

    private static final Logger log = LoggerFactory.getLogger(AuthMailService.class);

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String host;
    private final String from;
    private final String fromName;
    private final boolean logWhenUnconfigured;

    public AuthMailService(ObjectProvider<JavaMailSender> mailSender,
                           @Value("${spring.mail.host:}") String host,
                           @Value("${app.mail.from:}") String from,
                           @Value("${app.mail.from-name:Weave}") String fromName,
                           @Value("${app.mail.log-when-unconfigured:false}") boolean logWhenUnconfigured) {
        this.mailSender = mailSender;
        this.host = host;
        this.from = from;
        this.fromName = fromName;
        this.logWhenUnconfigured = logWhenUnconfigured;
    }

    public void sendVerificationCode(String to, String name, String code, long validMinutes) {
        send(to, "[Weave] 이메일 인증번호 " + code, """
                %s님, Weave 회원가입 인증번호입니다.

                인증번호: %s

                %d분 안에 가입 화면에 입력해 주세요.
                본인이 요청하지 않았다면 이 메일을 무시해 주세요.
                """.formatted(name, code, validMinutes), "인증번호 " + code);
    }

    public void sendCompanyVerificationCode(String to, String name, String code, long validMinutes) {
        send(to, "[Weave] 회사 이메일 인증번호 " + code,
                name + "님, 회사 이메일 인증번호는 " + code + "입니다. " + validMinutes
                        + "분 안에 입력해 주세요. 이 인증은 회사 역할·프로젝트 권한을 추가하지 않습니다.",
                "회사 이메일 인증번호 " + code);
    }

    public void sendPasswordResetLink(String to, String link, long validMinutes) {
        send(to, "[Weave] 비밀번호 재설정 안내", """
                아래 링크에서 새 비밀번호를 설정해 주세요.

                %s

                링크는 %d분 동안 한 번만 사용할 수 있어요.
                본인이 요청하지 않았다면 이 메일을 무시해 주세요. 비밀번호는 바뀌지 않습니다.
                """.formatted(link, validMinutes), "재설정 링크 " + link);
    }

    private void send(String to, String subject, String body, String localLogDetail) {
        if (!StringUtils.hasText(host)) {
            if (logWhenUnconfigured) {
                // 로컬 개발용: 메일 서버 없이 로그로 확인한다 (운영 설정에서는 켜지 않는다)
                log.warn("[메일 미설정 - 로컬 로그 출력] to={} subject={} {}", to, subject, localLogDetail);
                return;
            }
            throw new BusinessException(CommonErrorCode.MAIL_NOT_CONFIGURED);
        }
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null || !StringUtils.hasText(from)) {
            throw new BusinessException(CommonErrorCode.MAIL_NOT_CONFIGURED);
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(from, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body, false);
            sender.send(message);
        } catch (MailException | jakarta.mail.MessagingException | java.io.UnsupportedEncodingException ex) {
            // 받는 사람 주소는 로그에 남기되, 인증번호·링크(본문)는 남기지 않는다
            log.error("메일 발송 실패 to={} subject={}", to, subject.replaceAll("\\d{6}", "******"), ex);
            throw new BusinessException(CommonErrorCode.MAIL_SEND_FAILED);
        }
    }
}
