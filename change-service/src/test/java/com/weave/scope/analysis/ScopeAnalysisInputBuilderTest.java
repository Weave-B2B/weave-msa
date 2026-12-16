package com.weave.scope.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.dto.ReviewQuestionView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ScopeAnalysisInputBuilderTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID CHANGE_REQUEST_ID = UUID.randomUUID();
    private static final UUID BASELINE_ID = UUID.randomUUID();
    private static final UUID SOURCE_1 = UUID.randomUUID();
    private static final UUID SOURCE_2 = UUID.randomUUID();

    private final ScopeAnalysisInputBuilder builder = new ScopeAnalysisInputBuilder();

    @Test
    @DisplayName("AI 입력: context에 프로젝트·CR·기준선·기준일을 넣고 analysis_id는 비운다")
    void buildsContext() {
        JsonNode context = build(List.of(item(UUID.randomUUID(), "function", SOURCE_1, 0, 5, "AI"))).path("context");

        assertThat(context.path("project_id").asText()).isEqualTo(PROJECT_ID.toString());
        assertThat(context.path("case_id").asText()).isEqualTo(CHANGE_REQUEST_ID.toString());
        assertThat(context.path("request_revision").asInt()).isEqualTo(1);
        assertThat(context.path("baseline_id").asText()).isEqualTo(BASELINE_ID.toString());
        assertThat(context.path("baseline_as_of").asText()).isEqualTo("2026-10-05");
        assertThat(context.path("analysis_id").isNull()).isTrue();
        assertThat(context.path("scenario_id").isNull()).isTrue();
    }

    @Test
    @DisplayName("AI 입력: 원문 여러 개를 빈 줄로 잇고, 항목 위치(span)를 이어 붙인 원문 기준으로 옮긴다")
    void joinsSourcesAndMovesSpans() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        ObjectNode input = build(List.of(
                item(first, "function", SOURCE_1, 0, 5, "AI"),
                item(second, "FUNCTION", SOURCE_2, 0, 5, "HUMAN")));

        assertThat(input.path("message_text").asText()).isEqualTo("카카오페이 추가\n\n엑셀 다운");
        JsonNode items = input.path("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).path("item_id").asText()).isEqualTo(first.toString());
        assertThat(items.get(0).path("display_no").asText()).isEqualTo("R1");
        assertThat(items.get(0).path("spans").get(0).path("text").asText()).isEqualTo("카카오페이");
        assertThat(items.get(0).path("source").asText()).isEqualTo("ai");
        // 두 번째 원문은 "카카오페이 추가\n\n" 뒤(10번째 글자)부터
        assertThat(items.get(1).path("spans").get(0).path("start").asInt()).isEqualTo(10);
        assertThat(items.get(1).path("spans").get(0).path("text").asText()).isEqualTo("엑셀 다운");
        assertThat(items.get(1).path("item_type").asText()).isEqualTo("function");
        assertThat(items.get(1).path("source").asText()).isEqualTo("pm");
        assertThat(items.get(1).path("inferred").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("AI 입력: 항목 출처 HUMAN·PM은 source pm, AI는 ai")
    void mapsItemOriginToSource() {
        ObjectNode input = build(List.of(
                item(UUID.randomUUID(), "function", SOURCE_1, 0, 5, "HUMAN"),
                item(UUID.randomUUID(), "function", SOURCE_1, 0, 5, "PM"),
                item(UUID.randomUUID(), "function", SOURCE_1, 0, 5, "AI")));

        JsonNode items = input.path("items");
        assertThat(items).extracting(item -> item.path("source").asText()).containsExactly("pm", "pm", "ai");
    }

    @Test
    @DisplayName("AI 입력: 기능이 아닌 항목은 constraints로, 모르는 유형은 constraint로 보낸다")
    void nonFunctionItemsGoToConstraints() {
        ObjectNode input = build(List.of(
                item(UUID.randomUUID(), "function", SOURCE_1, 0, 5, "AI"),
                item(UUID.randomUUID(), "deadline", SOURCE_1, 6, 8, "AI"),
                item(UUID.randomUUID(), "etc", null, null, null, "AI")));

        assertThat(input.path("items")).hasSize(1);
        JsonNode constraints = input.path("constraints");
        assertThat(constraints).hasSize(2);
        assertThat(constraints.get(0).path("item_type").asText()).isEqualTo("deadline");
        assertThat(constraints.get(0).path("intent").asText()).isEqualTo("constraint");
        assertThat(constraints.get(1).path("item_type").asText()).isEqualTo("constraint");
        // 위치를 모르는 항목은 spans 비움 + inferred
        assertThat(constraints.get(1).path("spans")).isEmpty();
        assertThat(constraints.get(1).path("inferred").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("AI 입력: 저장된 intent를 그대로 보내고, 범위 판정 대상만 items로 보낸다 (#127)")
    void sendsStoredIntent() {
        ObjectNode input = build(List.of(
                withIntent("function", "confirmation"),
                withIntent("function", "inform"),
                withIntent("deadline", "confirmation"),
                withIntent("question", "confirmation")));

        JsonNode items = input.path("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).path("intent").asText()).isEqualTo("confirmation");
        assertThat(items.get(1).path("item_type").asText()).isEqualTo("question");
        JsonNode constraints = input.path("constraints");
        assertThat(constraints).hasSize(2);
        assertThat(constraints.get(0).path("intent").asText()).isEqualTo("inform");
        assertThat(constraints.get(1).path("intent").asText()).isEqualTo("confirmation");
    }

    private static ReviewItemsResponse.Item withIntent(String type, String intent) {
        return new ReviewItemsResponse.Item(UUID.randomUUID(), UUID.randomUUID(), "항목 " + type, type, null, null, null,
                "AI", null, List.of(), intent);
    }

    @Test
    @DisplayName("AI 입력: 빠진(retired) 항목은 넣지 않는다")
    void skipsRetiredItems() {
        ReviewItemsResponse.Item retired = new ReviewItemsResponse.Item(UUID.randomUUID(), UUID.randomUUID(), "빠진 항목",
                "function", SOURCE_1, 0, 5, "AI", OffsetDateTime.now(ZoneOffset.UTC), List.of());

        ObjectNode input = build(List.of(item(UUID.randomUUID(), "function", SOURCE_1, 0, 5, "AI"), retired));

        assertThat(input.path("items")).hasSize(1);
    }

    @Test
    @DisplayName("AI 입력: 답변이 있는 질문만 answers로 넣는다")
    void onlyAnsweredQuestions() {
        UUID answered = UUID.randomUUID();
        OffsetDateTime answeredAt = OffsetDateTime.of(2026, 11, 1, 3, 0, 0, 0, ZoneOffset.UTC);
        List<ReviewQuestionView> questions = List.of(
                new ReviewQuestionView(answered, null, "사진은 몇 장?", "3장", answeredAt, "ANSWERED"),
                new ReviewQuestionView(UUID.randomUUID(), null, "오픈일은?", null, null, "OPEN"));

        JsonNode answers = builder.build(PROJECT_ID, CHANGE_REQUEST_ID, BASELINE_ID, LocalDate.of(2026, 10, 5),
                reviewItems(List.of(item(UUID.randomUUID(), "function", SOURCE_1, 0, 5, "AI"))), questions).path("answers");

        assertThat(answers).hasSize(1);
        assertThat(answers.get(0).path("question_id").asText()).isEqualTo(answered.toString());
        assertThat(answers.get(0).path("text").asText()).isEqualTo("3장");
        assertThat(answers.get(0).path("answered_by").asText()).isEqualTo("pm");
        assertThat(answers.get(0).path("answered_at").asText()).isEqualTo(answeredAt.toString());
    }

    @Test
    @DisplayName("AI 입력: 기준일이 없으면 baseline_as_of는 null")
    void nullBaselineAsOf() {
        ObjectNode input = builder.build(PROJECT_ID, CHANGE_REQUEST_ID, BASELINE_ID, null,
                reviewItems(List.of(item(UUID.randomUUID(), "function", SOURCE_1, 0, 5, "AI"))), List.of());

        assertThat(input.path("context").path("baseline_as_of").isNull()).isTrue();
    }

    private ObjectNode build(List<ReviewItemsResponse.Item> items) {
        return builder.build(PROJECT_ID, CHANGE_REQUEST_ID, BASELINE_ID, LocalDate.of(2026, 10, 5), reviewItems(items), List.of());
    }

    private ReviewItemsResponse reviewItems(List<ReviewItemsResponse.Item> items) {
        return new ReviewItemsResponse(UUID.randomUUID(), CHANGE_REQUEST_ID, PROJECT_ID, BASELINE_ID,
                List.of(new ReviewItemsResponse.Source(SOURCE_1, "카카오페이 추가"), new ReviewItemsResponse.Source(SOURCE_2, "엑셀 다운")),
                items);
    }

    private ReviewItemsResponse.Item item(UUID id, String type, UUID sourceId, Integer start, Integer end, String origin) {
        return new ReviewItemsResponse.Item(id, UUID.randomUUID(), "항목 " + type, type, sourceId, start, end, origin);
    }
}
