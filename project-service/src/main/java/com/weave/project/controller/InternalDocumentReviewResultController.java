package com.weave.project.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.project.service.DocumentReviewResultHandler;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** change-service의 DOC_REVIEW 결과를 받는다. 성공 후 change가 ai_analysis를 완료 처리한다. */
@RestController
@RequestMapping("/internal/v1/document-reviews")
@RequiredArgsConstructor
public class InternalDocumentReviewResultController {
    private final DocumentReviewResultHandler handler;

    @PostMapping("/{documentReviewId}/ai-result")
    public ResponseEntity<Void> completed(@PathVariable UUID documentReviewId, @RequestBody Completed body) {
        handler.onCompleted(body.aiAnalysisId(), documentReviewId, body.output());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/ai-failures")
    public ResponseEntity<Void> failed(@RequestBody Failed body) {
        handler.onFailed(body.aiAnalysisId(), body.errorCode(), body.retryable());
        return ResponseEntity.noContent().build();
    }

    public record Completed(UUID aiAnalysisId, JsonNode output) {}
    public record Failed(UUID aiAnalysisId, String errorCode, boolean retryable) {}
}
