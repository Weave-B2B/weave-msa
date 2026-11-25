package com.weave.common.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 재설정 메일 링크의 token으로 새 비밀번호 저장 */
public record PasswordResetConfirmRequest(
        @NotBlank @Size(max = 100) String token,
        @NotBlank @Size(min = 12, max = 72) String newPassword
) { }
