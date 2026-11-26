package com.weave.changerequest.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateRequestNoteRequest(
        @NotBlank
        String body
) {
}