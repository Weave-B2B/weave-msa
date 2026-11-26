package com.weave.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 특정 파트의 업무와 무관하게 어디서든 날 수 있는 오류.
 * 파트 업무 규칙에서 나오는 오류는 여기 넣지 말고 각 파트의 XxxErrorCode에 둔다.
 */
@Getter
@RequiredArgsConstructor
public enum GlobalErrorCode implements ErrorCode {

    INVALID_INPUT(HttpStatus.BAD_REQUEST, "GLOBAL_INVALID_INPUT", "잘못된 요청입니다.", false),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "GLOBAL_UNAUTHORIZED", "인증이 필요합니다.", false),
    FORBIDDEN(HttpStatus.FORBIDDEN, "GLOBAL_FORBIDDEN", "접근 권한이 없습니다.", false),
    NOT_FOUND(HttpStatus.NOT_FOUND, "GLOBAL_NOT_FOUND", "대상을 찾을 수 없습니다.", false),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "GLOBAL_METHOD_NOT_ALLOWED", "지원하지 않는 요청 방식입니다.", false),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "GLOBAL_UNSUPPORTED_MEDIA_TYPE", "지원하지 않는 Content-Type입니다.", false),
    CONFLICT(HttpStatus.CONFLICT, "GLOBAL_CONFLICT", "현재 상태에서 처리할 수 없습니다.", false),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "GLOBAL_SERVICE_UNAVAILABLE", "연결된 서비스를 일시적으로 사용할 수 없습니다.", true),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "GLOBAL_INTERNAL_ERROR", "서버 오류가 발생했습니다.", true);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
