package com.weave.common.ai.dto.agent1;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * AI Server(FastAPI)의 POST /agent1/items 엔드포인트 요청 DTO.
 */
public record Agent1Request(
        Context context,
        @JsonProperty("message_text") String messageText,
        @JsonProperty("received_at") String receivedAt,
        List<AnswerDto> answers
) {
    public record Context(
            @JsonProperty("case_id") String caseId,
            @JsonProperty("project_id") String projectId,
            String title,
            @JsonProperty("request_revision") int requestRevision
    ) {}

    public record AnswerDto(
            @JsonProperty("answer_id") String answerId,
            @JsonProperty("question_id") String questionId,
            String text,
            String source
    ) {}

    public static Agent1Request of(
            String caseId,
            String projectId,
            String title,
            int requestRevision,
            String messageText,
            String receivedAt,
            List<AnswerDto> answers
    ) {
        return new Agent1Request(
                new Context(caseId, projectId, title, requestRevision),
                messageText,
                receivedAt,
                answers != null ? answers : List.of()
        );
    }
}
