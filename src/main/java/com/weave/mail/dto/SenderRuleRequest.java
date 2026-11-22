package com.weave.mail.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record SenderRuleRequest(
        @NotNull UUID projectId,
        @NotBlank @Email @Size(max = 320) String senderEmail
) {
}
