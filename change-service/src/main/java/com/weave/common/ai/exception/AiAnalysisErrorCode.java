package com.weave.common.ai.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum AiAnalysisErrorCode implements ErrorCode {
    DOC_REVIEW_TARGET_NOT_FOUND(HttpStatus.CONFLICT, "COMMON_DOC_REVIEW_TARGET_NOT_FOUND",
            "문서 검토 대상이 존재하지 않습니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
