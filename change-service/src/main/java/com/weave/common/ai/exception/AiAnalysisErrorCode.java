package com.weave.common.ai.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum AiAnalysisErrorCode implements ErrorCode {
    AI_ANALYSIS_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_AI_ANALYSIS_NOT_FOUND", "AI 분석을 찾을 수 없습니다.", false),
    AI_ANALYSIS_NOT_RETRYABLE(HttpStatus.CONFLICT, "COMMON_AI_ANALYSIS_NOT_RETRYABLE", "재시도할 수 없는 AI 분석입니다.", false),
    DOC_REVIEW_TARGET_NOT_FOUND(HttpStatus.CONFLICT, "COMMON_DOC_REVIEW_TARGET_NOT_FOUND", "문서 검토 대상이 존재하지 않습니다.", false);
    private final HttpStatus status; private final String code; private final String message; private final boolean retryable;
}
