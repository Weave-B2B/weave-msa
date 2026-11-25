package com.weave.common.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 비밀번호 재설정 메일 요청 */
public record PasswordResetRequest(
        @NotBlank @Email @Size(max = 320) String email
) { }
