package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** AI run_coordination.questions_within_limits와 같은 질문 게시 한도 규칙 (Clarifier V2 보류 해제 경로 보장). */
class RunCoordinationQuestionLimitTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private ObjectNode question(int n, String status, String blockLevel) {
        ObjectNode q = mapper.createObjectNode();
        q.put("question_id", "q-" + n);
        q.put("status", status);
        if ("open".equals(status)) q.putNull("answer"); else q.put("answer", "예");
        if (blockLevel != null) q.putObject("policy").put("block_level", blockLevel);
        return q;
    }

    private Map<String, JsonNode> all(List<ObjectNode> questions) {
        Map<String, JsonNode> map = new LinkedHashMap<>();
        questions.forEach(q -> map.put(q.path("question_id").asText(), q));
        return map;
    }

    private List<ObjectNode> resolved(int count) {
        List<ObjectNode> list = new ArrayList<>();
        for (int n = 0; n < count; n++) list.add(question(n, "resolved", "item"));
        return list;
    }

    @Test
    @DisplayName("기존 4개 이하 규칙은 그대로다")
    void firstFourQuestionsKeepTheOriginalRule() {
        List<ObjectNode> questions = List.of(question(0, "open", null), question(1, "open", "none"));
        assertThat(RunCoordinationService.questionsWithinLimits(all(questions), List.copyOf(questions))).isTrue();
        ObjectNode answered = question(2, "resolved", "item");
        assertThat(RunCoordinationService.questionsWithinLimits(all(List.of(answered)), List.of(answered))).isFalse();
    }

    @Test
    @DisplayName("앞선 질문이 해소되면 필수 후속 질문은 5번째부터 게시할 수 있다")
    void requiredFollowUpMayPassTheFourthQuestion() {
        List<ObjectNode> questions = resolved(4);
        ObjectNode required = question(4, "open", "item");
        questions.add(required);
        assertThat(RunCoordinationService.questionsWithinLimits(all(questions), List.of(required))).isTrue();
    }

    @Test
    @DisplayName("PM 회신 질문(reply-)은 질문 한도에 세지 않는다 (#147)")
    void replyQuestionsDoNotUseTheLimit() {
        List<ObjectNode> questions = new ArrayList<>();
        for (int n = 0; n < 4; n++) questions.add(question(n, "open", null));
        List<ObjectNode> replies = new ArrayList<>();
        for (int n = 0; n < 3; n++) {
            ObjectNode reply = question(n, "open", null);
            reply.put("question_id", "reply-C-" + n);
            replies.add(reply);
        }
        questions.addAll(replies);
        assertThat(RunCoordinationService.questionsWithinLimits(all(questions), List.copyOf(replies))).isTrue();
        ObjectNode fifth = question(9, "open", null);
        questions.add(fifth);
        assertThat(RunCoordinationService.questionsWithinLimits(all(questions), List.of(fifth))).isFalse();
    }

    @Test
    @DisplayName("선택 질문·열린 질문 5개 이상·전체 9개 이상은 거부한다")
    void optionalOverflowAndHardCeilingAreRejected() {
        List<ObjectNode> optional = resolved(4);
        ObjectNode extra = question(4, "open", "none");
        optional.add(extra);
        assertThat(RunCoordinationService.questionsWithinLimits(all(optional), List.of(extra))).isFalse();

        List<ObjectNode> openFive = new ArrayList<>();
        for (int n = 0; n < 5; n++) openFive.add(question(n, "open", "item"));
        assertThat(RunCoordinationService.questionsWithinLimits(all(openFive), List.of(openFive.get(4)))).isFalse();

        List<ObjectNode> nine = resolved(8);
        ObjectNode ninth = question(8, "open", "item");
        nine.add(ninth);
        assertThat(RunCoordinationService.questionsWithinLimits(all(nine), List.of(ninth))).isFalse();
    }
}
