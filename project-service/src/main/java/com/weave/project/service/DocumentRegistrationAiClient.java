package com.weave.project.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 문서 자동 등록 판단을 AI 서버에 요청한다 — POST {app.ai-server.base-url}/internal/v1/document-registration-judgments.
 * 첫 쪽 전사(스캔)가 들어가면 수십 초가 걸릴 수 있어 색인 요청보다 긴 시간 제한을 쓴다.
 */
@Component
public class DocumentRegistrationAiClient {

    static final String PATH = "/internal/v1/document-registration-judgments";
    static final String RECOMMEND_PATH = "/internal/v1/baseline-recommendations";
    static final String TOKEN_HEADER = "X-Internal-Token";

    private final String baseUrl;
    private final String serviceToken;
    private final RestClient restClient;

    public DocumentRegistrationAiClient(@Value("${app.ai-server.base-url:}") String baseUrl,
                                        @Value("${app.ai-server.registration-timeout:90s}") Duration timeout,
                                        @Value("${app.internal.service-token:}") String serviceToken,
                                        RestClient.Builder builder) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.serviceToken = serviceToken;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(timeout);
        this.restClient = builder.requestFactory(factory).build();
    }

    public boolean enabled() {
        return !baseUrl.isEmpty();
    }

    public record ArchiveDocument(String documentId, String title, String documentCode, String documentSubtype,
                                  Integer latestVersionNo, String latestFilename) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AiJudgment(String subtype, String subtypeConfidence, String title, String docNumber,
                             String versionLabel, String effectiveDate, Boolean draftOrUnapproved,
                             String draftEvidence, String link, String linkDocumentId, String linkConfidence,
                             String reason, Boolean scanned, com.fasterxml.jackson.databind.JsonNode masking) {
    }

    /** 실패(연결·시간 초과·5xx)는 예외로 올린다. 호출한 쪽이 "판단 실패"로 바꾼다 */
    public Optional<AiJudgment> judge(UUID projectId, String objectKey, String mimeType, String filename, List<ArchiveDocument> archive) {
        if (!enabled()) return Optional.empty();
        Map<String, Object> body = Map.of("projectId", projectId, "objectKey", objectKey, "mimeType", mimeType, "filename", filename,
                "archive", archive);
        return Optional.ofNullable(restClient.post()
                .uri(baseUrl + PATH)
                .header(TOKEN_HEADER, serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(AiJudgment.class));
    }

    /** 기준선 AI 추천 재료로 보낼 문서 */
    public record RecommendCandidate(String documentVersionId, String title, String subtype, Integer versionNo,
                                     boolean inCurrent, Integer currentVersionNo, String objectKey, String mimeType, String versionNote) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DocAssessment(String documentVersionId, String sameProject, String agreed, String effectiveDate,
                                String reason, Boolean textRead, String coverProject) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AiRecommendation(List<DocAssessment> documents, String summary, com.fasterxml.jackson.databind.JsonNode masking) {
    }

    /** 문서마다 같은 프로젝트인지·합의됐는지·효력일·한 줄 이유. 실패는 예외로 올린다 — 부른 쪽이 규칙만으로 추천한다 */
    public Optional<AiRecommendation> recommend(UUID projectId, String projectName, String customerName, List<RecommendCandidate> candidates) {
        if (!enabled()) return Optional.empty();
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("projectId", projectId);
        body.put("projectName", projectName);
        body.put("customerName", customerName);
        body.put("candidates", candidates);
        return Optional.ofNullable(restClient.post()
                .uri(baseUrl + RECOMMEND_PATH)
                .header(TOKEN_HEADER, serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(AiRecommendation.class));
    }
}
