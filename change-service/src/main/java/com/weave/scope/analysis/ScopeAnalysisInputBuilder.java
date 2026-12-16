package com.weave.scope.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.dto.ReviewQuestionView;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * C-01 AI 범위 분석 입력(Agent2Input, AI 스키마 0.3.0) JSON 만들기
 *
 * C 안에서 AI 입력 JSON을 만드는 곳은 여기 하나다 (결과 읽기는 ScopeAnalysisResultReader).
 * B·A에 없는 값은 기본값을 넣는다: request_revision 1, 답변자 pm. intent는 저장 값을 쓰고, 없으면(이전 항목)
 * 기능 change_request·그 외 constraint로 넣는다.
 * context.analysis_id는 비운다 (분석 ID는 G가 요청을 저장할 때 만든다).
 */
@Component
public class ScopeAnalysisInputBuilder {

    static final String FUNCTION = "function";
    // AI ItemType 중 function이 아닌 값. B 항목 유형이 이 중 하나가 아니면 constraint로 보낸다
    static final Set<String> CONSTRAINT_TYPES = Set.of("constraint", "deadline", "dependency", "question");
    static final String SOURCE_SEPARATOR = "\n\n";

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** B 항목 유형이 AI의 기능 항목(function)인지. 대소문자 무시 */
    public static boolean isFunction(String itemType) {
        return itemType != null && FUNCTION.equals(itemType.toLowerCase(Locale.ROOT));
    }

    /** ② 입력의 items(범위 판정 대상)로 보낼 항목인지 (#127). 나머지는 constraints로 보낸다 */
    public static boolean isAnalysisItem(ReviewItemsResponse.Item item) {
        return !item.retired() && item.analysisTarget();
    }

    /** items에서 빠진(retired) 항목은 넣지 않는다. 답변이 있는 질문만 answers로 넣는다 */
    public ObjectNode build(UUID projectId, UUID changeRequestId, UUID baselineId, LocalDate baselineAsOf,
                            ReviewItemsResponse reviewItems, List<ReviewQuestionView> questions) {
        ObjectNode input = objectMapper.createObjectNode();
        ObjectNode context = input.putObject("context");
        context.put("project_id", projectId.toString());
        context.put("case_id", changeRequestId.toString());
        context.put("request_revision", 1);
        context.put("baseline_id", baselineId.toString());
        if (baselineAsOf == null) {
            context.putNull("baseline_as_of");
        } else {
            context.put("baseline_as_of", baselineAsOf.toString());
        }
        context.putNull("analysis_id");
        context.putNull("scenario_id");

        // 원문이 여러 개면 빈 줄로 이어 붙이고, 원문마다 시작 위치를 기억해 항목 위치(span)를 옮긴다
        StringBuilder message = new StringBuilder();
        Map<UUID, Integer> sourceOffsets = new HashMap<>();
        for (ReviewItemsResponse.Source source : reviewItems.sources()) {
            if (!message.isEmpty()) {
                message.append(SOURCE_SEPARATOR);
            }
            sourceOffsets.put(source.requestSourceId(), message.length());
            message.append(source.originalText() == null ? "" : source.originalText());
        }
        String messageText = message.toString();
        input.put("message_text", messageText);
        input.putNull("a1_result_id");

        ArrayNode items = input.putArray("items");
        ArrayNode constraints = input.putArray("constraints");
        int displayNo = 0;
        for (ReviewItemsResponse.Item item : reviewItems.items()) {
            if (item.retired()) {
                continue;
            }
            displayNo++;
            String type = item.itemType() == null ? "" : item.itemType().toLowerCase(Locale.ROOT);
            boolean function = isFunction(type);
            ObjectNode node = (isAnalysisItem(item) ? items : constraints).addObject();
            node.put("item_id", item.requestItemId().toString());
            node.put("case_id", changeRequestId.toString());
            node.put("display_no", "R" + displayNo);
            node.put("item_type", function ? FUNCTION : (CONSTRAINT_TYPES.contains(type) ? type : "constraint"));
            node.put("intent", item.intent() != null ? item.intent() : function ? "change_request" : "constraint");
            node.put("text", item.content());
            boolean located = putSpan(node.putArray("spans"), item, sourceOffsets, messageText);
            node.put("source", isPmOrigin(item.itemOrigin()) ? "pm" : "ai");
            node.putArray("feature_candidates");
            node.put("inferred", !located);
            node.putNull("gold_origin");
        }

        ArrayNode answers = input.putArray("answers");
        for (ReviewQuestionView question : questions) {
            if (question.retired() || question.answer() == null || question.answer().isBlank()) {
                continue;
            }
            ObjectNode answer = answers.addObject();
            answer.put("answer_id", question.questionAnswerId().toString());
            answer.put("question_id", question.questionAnswerId().toString());
            answer.put("text", question.answer());
            answer.put("answered_by", "pm");
            answer.put("answered_at", question.answeredAt() == null ? null : question.answeredAt().toString());
            answer.putNull("source_ref");
            answer.put("verified", false);
        }
        return input;
    }

    // 원문 안 위치를 message_text 기준으로 옮긴다. 위치를 모르거나 범위를 벗어나면 비우고 false
    private boolean putSpan(ArrayNode spans, ReviewItemsResponse.Item item, Map<UUID, Integer> sourceOffsets, String messageText) {
        Integer offset = item.requestSourceId() == null ? null : sourceOffsets.get(item.requestSourceId());
        if (offset == null || item.sourceStart() == null || item.sourceEnd() == null || item.sourceStart() >= item.sourceEnd()) {
            return false;
        }
        int start = offset + item.sourceStart();
        int end = offset + item.sourceEnd();
        if (end > messageText.length()) {
            return false;
        }
        ObjectNode span = spans.addObject();
        span.put("start", start);
        span.put("end", end);
        span.put("text", messageText.substring(start, end));
        return true;
    }

    // B는 사람이 만든 항목을 HUMAN으로 저장한다. PM은 이전 값이라 같이 받는다
    private boolean isPmOrigin(String itemOrigin) {
        return "HUMAN".equalsIgnoreCase(itemOrigin) || "PM".equalsIgnoreCase(itemOrigin);
    }
}
