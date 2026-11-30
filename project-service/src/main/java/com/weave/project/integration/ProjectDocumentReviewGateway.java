package com.weave.project.integration;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.UUID;

/** #22에서 구현할 change-service 문서 검토·판정 창구. */
public interface ProjectDocumentReviewGateway {
    AiJob requestDocumentReview(UUID documentReviewId, UUID requestedBy, JsonNode input);
    List<DocumentJudgmentRef> getAiJudgmentRefs(UUID projectId, List<UUID> documentVersionIds);

    record AiJob(UUID aiAnalysisId, String status) {}
    record DocumentJudgmentRef(UUID changeRequestId, String crNumber, String changeRequestTitle,
            UUID reviewVersionId, UUID requestItemId, String itemContent, UUID aiAnalysisId, String label,
            UUID documentVersionId, UUID documentChunkId, String heading, Integer pageNumber, String quote) {}
}
