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
        List<AnswerDto> answers,
        // 회신 맥락(#111). 첫 메일·수동 원문은 null → 보내지 않는다 (이전 AI 서버와 호환)
        @JsonProperty("thread_context") List<ThreadMessageDto> threadContext,
        @JsonProperty("existing_items") List<ExistingItemDto> existingItems
) {
    private static final String DEFAULT_SENDER_ROLE = "고객";

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Context(
            @JsonProperty("project_id") String projectId,
            @JsonProperty("case_id") String caseId,
            @JsonProperty("request_revision") int requestRevision,
            @JsonProperty("baseline_id") String baselineId,
            @JsonProperty("baseline_as_of") String baselineAsOf
    ) {
        public Context(String projectId, String caseId, int requestRevision) {
            this(projectId, caseId, requestRevision, null, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AnswerDto(
            @JsonProperty("answer_id") String answerId,
            @JsonProperty("question_id") String questionId,
            String text,
            @JsonProperty("answered_by") String answeredBy,
            @JsonProperty("answered_at") String answeredAt
    ) {}

    /** 같은 스레드의 이전 메일 (맥락 전용) */
    public record ThreadMessageDto(
            @JsonProperty("message_id") String messageId,
            @JsonProperty("received_at") String receivedAt,
            @JsonProperty("sender_role") String senderRole,
            String text
    ) {}

    /** 현재 유효 항목 — 회신이 수정·철회하는 대상을 고를 때 쓴다 */
    public record ExistingItemDto(
            @JsonProperty("item_id") String itemId,
            @JsonProperty("item_type") String itemType,
            String text
    ) {}

    /** 회신 맥락을 붙인 요청 */
    public Agent1Request withThread(List<ThreadMessageDto> messages, List<ExistingItemDto> items) {
        return new Agent1Request(context, channel, receivedAt, senderRole, subject, messageText, answers,
                messages, items);
    }

    public static Agent1Request of(
            String caseId,
            String projectId,
            String title,
            int requestRevision,
            String messageText,
            String receivedAt,
            List<AnswerDto> answers
    ) {
        return of(caseId, projectId, title, requestRevision, messageText, receivedAt, answers, null, null);
    }

    public static Agent1Request of(
            String caseId,
            String projectId,
            String title,
            int requestRevision,
            String messageText,
            String receivedAt,
            List<AnswerDto> answers,
            String baselineId,
            String baselineAsOf
    ) {
        return new Agent1Request(
                new Context(projectId, caseId, Math.max(1, requestRevision), baselineId, baselineAsOf),
                "manual",
                receivedAt,
                DEFAULT_SENDER_ROLE,
                title,
                messageText,
                answers != null ? answers : List.of(),
                null,
                null
        );
    }
}
