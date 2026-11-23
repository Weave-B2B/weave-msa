package com.weave.global.exception;

/** 모든 API 공통 오류 응답 형식 (M-42) */
public record ErrorResponse(String code, String message, boolean retryable) {

    public static ErrorResponse of(ErrorCode errorCode, String message) {
        return new ErrorResponse(errorCode.getCode(), message, errorCode.isRetryable());
    }
}
