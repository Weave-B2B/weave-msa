package com.weave.scope.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.BusinessException;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.exception.ScopeErrorCode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * ai_analysis.result(Agent2Output, AI 스키마 0.3.x) JSON → ScopeAnalysisResult
 *
 * C 안에서 AI 결과 JSON을 읽는 곳은 여기 하나다. 형식이 틀리면 SCOPE_ANALYSIS_RESULT_INVALID.
 * 라벨별 근거 규칙(근거 없는 out_of_scope 등)은 결과를 받을 때 결과 처리기가 확인한다.
 */
@Component
public class ScopeAnalysisResultReader {

    static final String SUPPORTED_SCHEMA_PREFIX = "0.3.";

    public ScopeAnalysisResult read(JsonNode result) {
        if (result == null || !result.isObject()) {
            throw invalid("결과가 JSON 객체가 아닙니다.");
        }
        String schemaVersion = text(result.path("meta").path("schema_version"));
        if (schemaVersion == null || !schemaVersion.startsWith(SUPPORTED_SCHEMA_PREFIX)) {
            throw invalid("지원하지 않는 스키마 버전입니다: " + schemaVersion);
        }
        JsonNode assessments = result.path("assessments");
        if (!assessments.isArray()) {
            throw invalid("assessments가 없습니다.");
        }

        List<ScopeAnalysisResult.Assessment> read = new ArrayList<>();
        Set<UUID> itemIds = new HashSet<>();
        for (JsonNode node : assessments) {
            ScopeAnalysisResult.Assessment assessment = readAssessment(node);
            if (!itemIds.add(assessment.requestItemId())) {
                throw invalid("같은 항목이 두 번 있습니다: " + assessment.requestItemId());
            }
            read.add(assessment);
        }
        return new ScopeAnalysisResult(text(result.path("status")), List.copyOf(read), questionedItemIds(result));
    }

    private ScopeAnalysisResult.Assessment readAssessment(JsonNode node) {
        UUID requestItemId = uuid(node.path("item_id"));
        String labelValue = text(node.path("label"));
        AiScopeLabel label = AiScopeLabel.fromAiValue(labelValue);
        if (label == null) {
            throw invalid("알 수 없는 라벨입니다: " + labelValue);
        }
        List<ScopeAnalysisResult.Evidence> evidence = new ArrayList<>();
        for (JsonNode e : node.path("evidence")) {
            evidence.add(new ScopeAnalysisResult.Evidence(
                    text(e.path("doc_id")),
                    text(e.path("doc_version")),
                    text(e.path("section_id")),
                    e.path("page").isInt() ? e.path("page").asInt() : null,
                    text(e.path("quote")),
                    text(e.path("role")),
                    text(e.path("match_type")),
                    e.path("verified").isBoolean() ? e.path("verified").asBoolean() : null,
                    text(e.path("locator"))
            ));
        }
        return new ScopeAnalysisResult.Assessment(
                requestItemId,
                label,
                text(node.path("rationale")),
                text(node.path("evidence_level")),
                texts(node.path("missing_info")),
                texts(node.path("uncertainties")),
                text(node.path("approved_change_ref")),
                List.copyOf(evidence)
        );
    }

    private Set<UUID> questionedItemIds(JsonNode result) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (JsonNode question : result.path("questions")) {
            for (JsonNode itemId : question.path("item_ids")) {
                ids.add(uuid(itemId));
            }
        }
        return Set.copyOf(ids);
    }

    // item_id는 C가 보낸 request_item_id(UUID 문자열)
    private UUID uuid(JsonNode node) {
        String value = text(node);
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw invalid("항목 ID가 UUID가 아닙니다: " + value);
        }
    }

    // 없거나 null이면 null
    private String text(JsonNode node) {
        return node.isTextual() ? node.asText() : null;
    }

    private List<String> texts(JsonNode node) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : node) {
            if (value.isTextual()) {
                values.add(value.asText());
            }
        }
        return List.copyOf(values);
    }

    private BusinessException invalid(String detail) {
        return new BusinessException(ScopeErrorCode.ANALYSIS_RESULT_INVALID, "AI 분석 결과 형식이 올바르지 않습니다. " + detail);
    }
}
