package com.weave.common.exception;
import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
@Getter @RequiredArgsConstructor
public enum PasswordChangeErrorCode implements ErrorCode {
 PASSWORD_CHANGE_UNAVAILABLE(HttpStatus.FORBIDDEN, "COMMON_PASSWORD_CHANGE_UNAVAILABLE", "이 계정의 비밀번호는 외부 로그인 제공자에서 관리합니다.", false),
 PASSWORD_CURRENT_INVALID(HttpStatus.BAD_REQUEST, "COMMON_PASSWORD_CURRENT_INVALID", "현재 비밀번호가 올바르지 않습니다.", false),
 PASSWORD_UNCHANGED(HttpStatus.BAD_REQUEST, "COMMON_PASSWORD_UNCHANGED", "현재 비밀번호와 다른 새 비밀번호를 입력해 주세요.", false);
 private final HttpStatus status;
 private final String code;
 private final String message;
 private final boolean retryable;
}
