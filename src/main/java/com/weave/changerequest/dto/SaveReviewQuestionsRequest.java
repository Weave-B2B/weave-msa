package com.weave.changerequest.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public record SaveReviewQuestionsRequest(
        @NotNull @Min(0) Long expectedItemRevision,
        @NotNull @Min(0) Long expectedQuestionRevision,
        @NotBlank String reason,
        @NotNull List<@NotNull @Valid Question> questions
) {
    public record Question(
            UUID questionAnswerId,
            UUID requestItemId,
            @NotBlank String question,
            String answer
    ) {
    }
}
