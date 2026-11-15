package com.weave.common.ai.dto.agent1;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * AI Server(FastAPI)의 POST /agent1/items 엔드포인트 요청 DTO.
 * AI 서버 스키마(schema.schemas.Agent1Input, extra=forbid)와 필드가 정확히 일치해야 한다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Agent1Request(
        Context context,
        String channel,
        @JsonProperty("received_at") String receivedAt,
        @JsonProperty("sender_role") String senderRole,
        String subject,
        @JsonProperty("message_text") String messageText,
        List<AnswerDto> answers
) {
    private static final String DEFAULT_SENDER_ROLE = "고객";

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Context(
            @JsonProperty("project_id") String projectId,
            @JsonProperty("case_id") String caseId,
            @JsonProperty("request_revision") int requestRevision
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AnswerDto(
            @JsonProperty("answer_id") String answerId,
            @JsonProperty("question_id") String questionId,
            String text,
            @JsonProperty("answered_by") String answeredBy,
            @JsonProperty("answered_at") String answeredAt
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
                new Context(projectId, caseId, Math.max(1, requestRevision)),
                "manual",
                receivedAt,
                DEFAULT_SENDER_ROLE,
                title,
                messageText,
                answers != null ? answers : List.of()
        );
    }
}
