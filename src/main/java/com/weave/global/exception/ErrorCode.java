package com.weave.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 공통 오류 코드 (M-42: 오류 코드, 메시지, 재시도 가능 여부).
 * 파트별 코드는 접두어로 구분해서 추가한다. 예) PROJECT_NOT_FOUND, CR_ALREADY_FROZEN
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    INVALID_INPUT(HttpStatus.BAD_REQUEST, "COMMON_400", "잘못된 요청입니다.", false),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "COMMON_401", "인증이 필요합니다.", false),
    FORBIDDEN(HttpStatus.FORBIDDEN, "COMMON_403", "접근 권한이 없습니다.", false),
    NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_404", "대상을 찾을 수 없습니다.", false),
    CONFLICT(HttpStatus.CONFLICT, "COMMON_409", "현재 상태에서 처리할 수 없습니다.", false),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "COMMON_500", "서버 오류가 발생했습니다.", true);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
