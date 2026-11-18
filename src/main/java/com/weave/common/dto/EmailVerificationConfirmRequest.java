package com.weave.common.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 이메일 가입 2단계: 메일로 받은 6자리 인증번호 확인 */
public record EmailVerificationConfirmRequest(
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Pattern(regexp = "\\d{6}", message = "인증번호는 숫자 6자리입니다.") String code
) { }
