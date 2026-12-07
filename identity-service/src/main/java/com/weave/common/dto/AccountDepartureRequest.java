package com.weave.common.dto;

import jakarta.validation.constraints.*;

public record AccountDepartureRequest(@Size(max = 72) String currentPassword,
        @Size(max = 8192) String idToken, @NotBlank @Size(max = 32) String confirmation) {
    @AssertTrue(message = "현재 비밀번호 또는 Google 재인증 중 하나를 입력해 주세요.")
    public boolean isSingleCredentialProvided() {
        boolean password = currentPassword != null && !currentPassword.isBlank();
        boolean google = idToken != null && !idToken.isBlank();
        return password != google;
    }
    @Override public String toString() { return "AccountDepartureRequest[REDACTED]"; }
}
