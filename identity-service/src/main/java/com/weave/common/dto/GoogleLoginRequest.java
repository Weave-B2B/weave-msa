package com.weave.common.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 프론트엔드 Google Identity Services에서 받은 ID Token을 전달한다. */
public record GoogleLoginRequest(
        @NotBlank(message = "idToken은 필수입니다.")
        @Size(max = 8192, message = "idToken 길이가 너무 깁니다.")
        String idToken
) {
}
