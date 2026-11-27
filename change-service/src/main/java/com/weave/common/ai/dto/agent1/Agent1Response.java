package com.weave.common.ai.dto.agent1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * AI Server(FastAPI)의 POST /agent1/items 엔드포인트 응답 DTO.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Agent1Response(
        JsonNode context,
        String status,
        List<ItemDto> items,
        List<QuestionDto> questions,
        MetaDto meta,
        // 원문 요약 1~3문장 (#111). 맥락 미지원 AI 서버는 null
        String summary,
        // 목록용 짧은 제목(공백 포함 20자, #115). 미지원 AI 서버는 null
        String title
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SpanDto(
            int start,
            int end,
            String text
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ItemDto(
            @JsonProperty("item_id") String itemId,
            @JsonProperty("item_type") String itemType,
            String intent,
            String text,
            List<SpanDto> spans,
            @JsonProperty("conditional_followup") String conditionalFollowup,
            Boolean inferred,
            @JsonProperty("change_kind") String changeKind,
            // 회신 분석만: new·update·retract, 대상은 Agent1Request.existing_items의 item_id (그 외 null)
            String action,
            @JsonProperty("target_item_id") String targetItemId
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record QuestionDto(
            @JsonProperty("question_id") String questionId,
            @JsonProperty("item_ids") List<String> itemIds,
            String field,
            String text,
            boolean blocking,
            String status
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MetaDto(
            @JsonProperty("result_id") String resultId,
            @JsonProperty("created_at") String createdAt,
            String model
    ) {}
}
