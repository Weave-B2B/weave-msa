package com.weave.common.exception;
import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
@Getter @RequiredArgsConstructor
public enum ProjectPermissionErrorCode implements ErrorCode {
    PROJECT_READ_ONLY(HttpStatus.FORBIDDEN, "COMMON_PROJECT_READ_ONLY", "이 프로젝트에서는 조회만 할 수 있습니다.", false);
    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
