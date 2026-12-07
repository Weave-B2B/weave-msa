package com.weave.common.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record GoogleAccountLinkRequest(
        @NotBlank @Size(max = 8192) String idToken,
        @NotBlank @Size(max = 72) String currentPassword
) {
    @Override public String toString() { return "GoogleAccountLinkRequest[REDACTED]"; }
}
