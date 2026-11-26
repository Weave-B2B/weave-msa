package com.weave.changerequest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record CreateChangeRequestRequest(
        @NotBlank
        @Size(max = 500)
        String title,

        UUID assigneeMemberId,

        @NotBlank
        @Size(max = 30)
        String priority,

        @NotBlank
        String originalText,

        @Size(max = 500)
        String requester,

        @Size(max = 500)
        String recipient,

        @NotBlank
        @Size(max = 30)
        String channel,

        @NotNull
        OffsetDateTime receivedAt,

        List<@NotNull UUID> fileObjectIds
) {
}