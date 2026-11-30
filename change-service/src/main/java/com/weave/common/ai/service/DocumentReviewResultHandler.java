package com.weave.common.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.common.ai.facade.AiResultHandler;
import com.weave.common.ai.integration.DocumentReviewProjectGateway;
import com.weave.common.ai.exception.AiAnalysisErrorCode;
import com.weave.global.exception.BusinessException;
import com.weave.global.internalapi.RemoteBusinessException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class DocumentReviewResultHandler implements AiResultHandler {
    private final DocumentReviewProjectGateway projectGateway;
    @Override public String analysisType() { return "DOC_REVIEW"; }
    @Override public void onCompleted(UUID aiAnalysisId, UUID documentReviewId, JsonNode output) {
        try {
            projectGateway.reportCompleted(documentReviewId, aiAnalysisId, output);
        } catch (RemoteBusinessException exception) {
            if (exception.getStatus().value() == 404) {
                log.warn("DOC_REVIEW 대상 없음: aiAnalysisId={}, documentReviewId={}", aiAnalysisId, documentReviewId);
                throw new BusinessException(AiAnalysisErrorCode.DOC_REVIEW_TARGET_NOT_FOUND);
            }
            throw exception;
        }
    }
    @Override public void onFailed(UUID aiAnalysisId, String errorCode, boolean retryable) {
        try {
            projectGateway.reportFailed(aiAnalysisId, errorCode, retryable);
        } catch (RemoteBusinessException exception) {
            if (exception.getStatus().value() == 404) {
                log.warn("DOC_REVIEW 실패 대상 없음: aiAnalysisId={}", aiAnalysisId);
                return;
            }
            throw exception;
        }
    }
}
