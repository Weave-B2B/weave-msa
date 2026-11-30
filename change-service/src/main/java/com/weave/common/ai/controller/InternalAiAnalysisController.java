package com.weave.common.ai.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.common.ai.service.AiAnalysisService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import com.weave.common.ai.dto.AiJobView;

/**
 * AI Server 전용 내부 API — 분석 결과·실패 수신. 서비스 토큰(X-Internal-Token)으로 인증한다(/internal/** 인터셉터).
 * 결과 검증·반영은 분석 유형별 결과 처리기(AiResultHandler)가 한다. 같은 결과가 다시 와도 완료된 분석은 건너뛴다.
 */
@RestController
@RequestMapping("/internal/v1/ai-analyses")
@RequiredArgsConstructor
public class InternalAiAnalysisController {

    private final AiAnalysisService aiAnalysisService;
    private final com.weave.common.ai.facade.AiAnalysisFacade aiAnalysisFacade;

    /** body = AI 출력 JSON 그대로 (범위 분석이면 Agent2Output) */
    @PostMapping("/{aiAnalysisId}/complete")
    public ResponseEntity<Void> complete(@PathVariable UUID aiAnalysisId, @RequestBody JsonNode output) {
        aiAnalysisService.complete(aiAnalysisId, output);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{aiAnalysisId}/fail")
    public ResponseEntity<Void> fail(@PathVariable UUID aiAnalysisId, @Valid @RequestBody FailRequest request) {
        aiAnalysisService.fail(aiAnalysisId, request.errorCode(), request.retryable());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/document-reviews")
    public AiJobView requestDocumentReview(@RequestBody DocumentReviewRequest request) {
        return aiAnalysisFacade.requestDocumentReview(request.documentReviewId(), request.requestedBy(), request.input());
    }

    public record FailRequest(@NotBlank @Size(max = 100) String errorCode, @NotNull Boolean retryable) {
    }
    public record DocumentReviewRequest(@NotNull UUID documentReviewId, @NotNull UUID requestedBy,
                                        @NotNull JsonNode input) {}
}
