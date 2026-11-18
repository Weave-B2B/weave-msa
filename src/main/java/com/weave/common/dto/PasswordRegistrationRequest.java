package com.weave.common.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 이메일 가입. verificationToken은 이메일 인증번호 확인(POST /api/v1/auth/email-verifications/confirm)에서 받은 값이다. */
public record PasswordRegistrationRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(min = 12, max = 72) String password,
        @NotBlank(message = "이메일 인증이 필요합니다.") @Size(max = 100) String verificationToken
) { }
