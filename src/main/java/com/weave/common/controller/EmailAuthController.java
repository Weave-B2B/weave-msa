package com.weave.common.controller;

import com.weave.common.dto.EmailVerificationConfirmRequest;
import com.weave.common.dto.EmailVerificationConfirmResponse;
import com.weave.common.dto.EmailVerificationRequest;
import com.weave.common.dto.PasswordResetConfirmRequest;
import com.weave.common.dto.PasswordResetRequest;
import com.weave.common.service.EmailVerificationService;
import com.weave.common.service.PasswordResetService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 이메일 가입 인증번호와 비밀번호 재설정 (로그인 전에 쓰는 API).
 * 가입 자체는 기존 POST /api/v1/auth/register에 verificationToken을 함께 보낸다.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class EmailAuthController {

    private final EmailVerificationService emailVerificationService;
    private final PasswordResetService passwordResetService;

    public EmailAuthController(EmailVerificationService emailVerificationService,
                               PasswordResetService passwordResetService) {
        this.emailVerificationService = emailVerificationService;
        this.passwordResetService = passwordResetService;
    }

    /** 6자리 인증번호 메일 발송 (재발송도 같은 API). 이미 가입된 이메일이면 409 */
    @PostMapping("/email-verifications")
    public ResponseEntity<Void> sendVerificationCode(@Valid @RequestBody EmailVerificationRequest request) {
        emailVerificationService.sendCode(request.name(), request.email());
        return ResponseEntity.accepted().build();
    }

    /** 인증번호 확인 → 가입용 일회용 토큰 */
    @PostMapping("/email-verifications/confirm")
    public EmailVerificationConfirmResponse confirmVerificationCode(@Valid @RequestBody EmailVerificationConfirmRequest request) {
        EmailVerificationService.ConfirmedVerification confirmed = emailVerificationService.confirm(request.email(), request.code());
        return new EmailVerificationConfirmResponse(confirmed.verificationToken(), confirmed.expiresInSeconds());
    }

    /** 재설정 링크 메일 발송. 가입 여부를 드러내지 않도록 항상 202 */
    @PostMapping("/password-resets")
    public ResponseEntity<Void> requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
        passwordResetService.request(request.email());
        return ResponseEntity.accepted().build();
    }

    /** 새 비밀번호 저장 → 모든 기기에서 로그아웃 */
    @PostMapping("/password-resets/confirm")
    public ResponseEntity<Void> confirmPasswordReset(@Valid @RequestBody PasswordResetConfirmRequest request) {
        passwordResetService.confirm(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }
}
