package com.weave.scope.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.global.exception.BusinessException;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.exception.ScopeErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScopeAnalysisResultReaderTest {

    // AI 팀 예시 04_A2_expected.json의 ID를 BE UUID로 바꾼 것
    private static final String EXAMPLE = "/scope/a2-output-example.json";
    private static final UUID EXAMPLE_ITEM_ID = UUID.fromString("1f2e3d4c-5b6a-4978-8a6b-5c4d3e2f1a0b");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ScopeAnalysisResultReader reader = new ScopeAnalysisResultReader();

    @Test
    @DisplayName("AI 예시 결과를 항목별 라벨·근거로 읽는다")
    void readsExample() throws IOException {
        ScopeAnalysisResult result = reader.read(example());

        assertThat(result.status()).isEqualTo("READY_FOR_REVIEW");
        assertThat(result.questionedItemIds()).isEmpty();
        assertThat(result.assessments()).hasSize(1);
        ScopeAnalysisResult.Assessment assessment = result.assessments().get(0);
        assertThat(assessment.requestItemId()).isEqualTo(EXAMPLE_ITEM_ID);
        assertThat(assessment.label()).isEqualTo(AiScopeLabel.OUT_OF_SCOPE);
        assertThat(assessment.evidenceLevel()).isEqualTo("strong");
        assertThat(assessment.rationale()).startsWith("구매 후기");
        assertThat(assessment.missingInfo()).isEmpty();
        assertThat(assessment.approvedChangeRef()).isNull();
        assertThat(assessment.evidence()).hasSize(2);
        ScopeAnalysisResult.Evidence first = assessment.evidence().get(0);
        assertThat(first.sectionId()).isEqualTo("F-11");
        assertThat(first.page()).isEqualTo(2);
        assertThat(first.role()).isEqualTo("basis");
        assertThat(first.matchType()).isEqualTo("direct");
        assertThat(first.verified()).isTrue();
        assertThat(assessment.evidence().get(1).role()).isEqualTo("policy");
    }

    @Test
    @DisplayName("라벨 4개를 모두 읽는다 (approved_change 포함)")
    void readsAllLabels() throws IOException {
        for (String value : new String[]{"in_scope", "out_of_scope", "unclear", "approved_change"}) {
            ObjectNode result = example();
            assessment(result).put("label", value);

            assertThat(reader.read(result).assessments().get(0).label())
                    .isEqualTo(AiScopeLabel.valueOf(value.toUpperCase()));
        }
    }

    @Test
    @DisplayName("근거가 없고 확인 질문이 있는 unclear 항목을 읽는다")
    void readsUnclearWithQuestion() throws IOException {
        ObjectNode result = example();
        ObjectNode assessment = assessment(result);
        assessment.put("label", "unclear");
        assessment.putArray("evidence");
        assessment.putNull("evidence_level");
        assessment.putArray("missing_info").add("photo_limit");
        ObjectNode question = result.putArray("questions").addObject();
        question.putArray("item_ids").add(EXAMPLE_ITEM_ID.toString());

        ScopeAnalysisResult read = reader.read(result);

        assertThat(read.assessments().get(0).evidence()).isEmpty();
        assertThat(read.assessments().get(0).evidenceLevel()).isNull();
        assertThat(read.assessments().get(0).missingInfo()).containsExactly("photo_limit");
        assertThat(read.questionedItemIds()).containsExactly(EXAMPLE_ITEM_ID);
    }

    @Test
    @DisplayName("스키마 버전이 0.3.x가 아니면 읽지 않는다")
    void rejectsUnknownSchemaVersion() throws IOException {
        ObjectNode result = example();
        ((ObjectNode) result.path("meta")).put("schema_version", "0.4.0");

        assertInvalid(result);
    }

    @Test
    @DisplayName("스키마 버전이 없으면 읽지 않는다")
    void rejectsMissingSchemaVersion() throws IOException {
        ObjectNode result = example();
        result.remove("meta");

        assertInvalid(result);
    }

    @Test
    @DisplayName("항목 ID가 UUID가 아니면 읽지 않는다 (AI 데이터셋 ID 등)")
    void rejectsNonUuidItemId() throws IOException {
        ObjectNode result = example();
        assessment(result).put("item_id", "CR-A-001-1");

        assertInvalid(result);
    }

    @Test
    @DisplayName("알 수 없는 라벨이면 읽지 않는다")
    void rejectsUnknownLabel() throws IOException {
        ObjectNode result = example();
        assessment(result).put("label", "maybe");

        assertInvalid(result);
    }

    @Test
    @DisplayName("같은 항목이 두 번 있으면 읽지 않는다")
    void rejectsDuplicateItem() throws IOException {
        ObjectNode result = example();
        ArrayNode assessments = (ArrayNode) result.path("assessments");
        assessments.add(assessments.get(0).deepCopy());

        assertInvalid(result);
    }

    @Test
    @DisplayName("assessments가 없거나 JSON 객체가 아니면 읽지 않는다")
    void rejectsMissingAssessments() throws IOException {
        ObjectNode result = example();
        result.remove("assessments");

        assertInvalid(result);
        assertInvalid(null);
        assertInvalid(objectMapper.createArrayNode());
    }

    private void assertInvalid(JsonNode result) {
        assertThatThrownBy(() -> reader.read(result))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.ANALYSIS_RESULT_INVALID);
    }

    private ObjectNode example() throws IOException {
        try (InputStream in = getClass().getResourceAsStream(EXAMPLE)) {
            return (ObjectNode) objectMapper.readTree(in);
        }
    }

    private ObjectNode assessment(ObjectNode result) {
        return (ObjectNode) result.path("assessments").get(0);
    }
}
