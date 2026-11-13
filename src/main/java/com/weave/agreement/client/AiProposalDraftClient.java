package com.weave.agreement.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

/**
 * AI Server의 Agent3 제안서 문안 생성 API(/agent3/proposal-draft)를 호출하는 HTTP 클라이언트.
 */
@Slf4j
@Component
public class AiProposalDraftClient {

    private final RestClient restClient;
    private final String internalToken;

    public AiProposalDraftClient(
            @Value("${app.ai.base-url:http://localhost:8000}") String baseUrl,
            @Value("${app.ai.internal-token:test-token}") String internalToken,
            RestClient.Builder restClientBuilder
    ) {
        this.restClient = restClientBuilder.baseUrl(baseUrl).build();
        this.internalToken = internalToken;
    }

    public ProposalDraftAiResponse generateDraft(ProposalDraftAiRequest request) {
        return restClient.post()
                .uri("/agent3/proposal-draft")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Internal-Token", internalToken)
                .body(request)
                .retrieve()
                .body(ProposalDraftAiResponse.class);
    }

    public record ProposalDraftAiRequest(
            @JsonProperty("case_id") String caseId,
            @JsonProperty("project_id") String projectId,
            @JsonProperty("review_version_id") String reviewVersionId,
            @JsonProperty("request_items") List<String> requestItems,
            @JsonProperty("tasks") List<String> tasks,
            @JsonProperty("total_price") long totalPrice,
            @JsonProperty("currency") String currency,
            @JsonProperty("model") String model
    ) {}

    public record ProposalDraftAiResponse(
            String subject,
            String body,
            String model
    ) {}
}
