package com.weave.project.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.entity.DocumentReview;
import com.weave.project.entity.DocumentReviewFinding;
import com.weave.project.repository.DocumentReviewFindingRepository;
import com.weave.project.repository.DocumentReviewRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * DOC_REVIEW 분석 결과 반영 (#127). AI 결과: {"findings":[{type, items, title, explanation, confidence, change, source}],
 * "unchecked":[...], "coverage":{...}}. 항목 키는 "문서버전ID@v번호#항목ID"이고 이번 검토 대상 버전만 허용한다.
 * 형식이 맞지 않으면 BusinessException(400)으로 거부한다 → 공통 처리에서 OUTPUT_INVALID 실패로 남는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentReviewResultHandler {

    static final Set<String> TYPES = Set.of("CHANGE", "SCOPE_MISMATCH", "MISSING", "VALUE_MISMATCH", "EFFECT_APPROVAL",
            "PRIOR_JUDGMENT_IMPACT", "UNCHECKED");
    static final Set<String> CHANGES = Set.of("added", "removed", "modified", "reverted");
    static final Set<String> CONFIDENCES = Set.of("high", "medium", "low");

    private final DocumentReviewRepository reviewRepository;
    private final DocumentReviewFindingRepository findingRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public String analysisType() {
        return DocumentReviewService.ANALYSIS_TYPE;
    }

    @Transactional
    public void onCompleted(UUID aiAnalysisId, UUID documentReviewId, JsonNode output) {
        DocumentReview review = reviewRepository.findById(documentReviewId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "문서 검토를 찾을 수 없습니다."));
        if (findingRepository.existsByDocumentReviewId(documentReviewId)) {
            return;   // 같은 결과가 다시 옴
        }
        Set<String> versionIds = new HashSet<>();
        try {
            objectMapper.readTree(review.getTargets()).forEach(t -> versionIds.add(t.path("documentVersionId").asText()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        JsonNode findings = output.path("findings");
        if (!findings.isArray()) {
            throw invalid("findings 배열이 없습니다.");
        }
        List<DocumentReviewFinding> rows = new ArrayList<>();
        int no = 0;
        for (JsonNode f : findings) {
            String type = f.path("type").asText();
            if (!TYPES.contains(type)) {
                throw invalid("알 수 없는 문제 종류입니다: " + type);
            }
            String title = f.path("title").asText("").strip();
            if (title.isEmpty()) {
                throw invalid("제목이 없는 문제 후보가 있습니다.");
            }
            List<String> keys = new ArrayList<>();
            f.path("items").forEach(k -> keys.add(k.asText()));
            for (String key : keys) {
                int at = key.indexOf('@');
                if (at <= 0 || !versionIds.contains(key.substring(0, at))) {
                    throw invalid("검토 대상이 아닌 항목 키입니다: " + key);
                }
            }
            if (keys.isEmpty() && !"UNCHECKED".equals(type)) {
                throw invalid("근거 항목이 없는 문제 후보가 있습니다: " + title);
            }
            String change = text(f, "change");
            if (change != null && !CHANGES.contains(change)) {
                throw invalid("알 수 없는 변경 종류입니다: " + change);
            }
            String confidence = text(f, "confidence");
            if (confidence != null && !CONFIDENCES.contains(confidence)) {
                throw invalid("알 수 없는 신뢰도입니다: " + confidence);
            }
            String source = "system".equals(f.path("source").asText()) ? "system" : "agent";
            rows.add(DocumentReviewFinding.of(documentReviewId, ++no, type, source, change, truncate(title, 500),
                    text(f, "explanation"), confidence, write(objectMapper.valueToTree(keys))));
        }
        carryHandling(review, rows);
        findingRepository.saveAll(rows);
        review.complete(write(output.path("unchecked")), write(output.path("coverage")), OffsetDateTime.now(clock));
    }

    /**
     * 같은 문서 조합(같은 target_key)의 직전 완료 검토에서, 종류와 근거 항목이 같은 후보의 담당자 확인을 이어 붙인다.
     * 제목·설명은 모델이 매번 다르게 쓸 수 있어 비교하지 않는다.
     */
    private void carryHandling(DocumentReview review, List<DocumentReviewFinding> rows) {
        reviewRepository.findByProjectIdAndTargetKeyOrderByRequestedAtDesc(review.getProjectId(), review.getTargetKey()).stream()
                .filter(r -> !r.getDocumentReviewId().equals(review.getDocumentReviewId()))
                .filter(r -> r.getReviewStatus() == com.weave.project.entity.enums.DocumentReviewStatus.COMPLETED)
                .findFirst()
                .ifPresent(prev -> {
                    java.util.Map<String, DocumentReviewFinding> previous = new java.util.HashMap<>();
                    findingRepository.findByDocumentReviewIdOrderByFindingNoAsc(prev.getDocumentReviewId())
                            .forEach(f -> previous.putIfAbsent(identity(f), f));
                    rows.forEach(f -> {
                        DocumentReviewFinding match = previous.get(identity(f));
                        if (match != null) {
                            f.carryHandlingFrom(match);
                        }
                    });
                });
    }

    private String identity(DocumentReviewFinding f) {
        List<String> keys = new ArrayList<>();
        try {
            objectMapper.readTree(f.getItemKeys() == null ? "[]" : f.getItemKeys()).forEach(k -> keys.add(k.asText()));
        } catch (JsonProcessingException e) {
            return f.getFindingType() + "|?" + f.getDocumentReviewFindingId();
        }
        java.util.Collections.sort(keys);
        return f.getFindingType() + "|" + f.getChangeKind() + "|" + String.join(",", keys);
    }

    @Transactional
    public void onFailed(UUID aiAnalysisId, String errorCode, boolean retryable) {
        reviewRepository.findByAiAnalysisId(aiAnalysisId)
                .ifPresentOrElse(r -> r.fail(errorCode, retryable, OffsetDateTime.now(clock)),
                        () -> log.warn("[문서 검토 실패] 검토를 찾지 못함 aiAnalysisId={}", aiAnalysisId));
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() || v.asText().isBlank() ? null : v.asText();
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String write(JsonNode value) {
        try {
            return value == null || value.isMissingNode() ? null : objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(GlobalErrorCode.INVALID_INPUT, message);
    }
}
