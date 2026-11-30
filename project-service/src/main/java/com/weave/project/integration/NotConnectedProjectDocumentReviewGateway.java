package com.weave.project.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.BusinessException;
import com.weave.project.exception.ProjectErrorCode;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedProjectDocumentReviewGateway implements ProjectDocumentReviewGateway {
    private BusinessException unavailable() { return new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED); }
    public AiJob requestDocumentReview(UUID a, UUID b, JsonNode c) { throw unavailable(); }
    public List<DocumentJudgmentRef> getAiJudgmentRefs(UUID a, List<UUID> b) { throw unavailable(); }
}
