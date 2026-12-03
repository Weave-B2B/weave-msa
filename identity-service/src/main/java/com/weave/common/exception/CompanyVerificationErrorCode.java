package com.weave.common.exception;
import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
@Getter @RequiredArgsConstructor
public enum CompanyVerificationErrorCode implements ErrorCode {
 COMPANY_EMAIL_VERIFICATION_REQUIRED(HttpStatus.FORBIDDEN, "COMMON_COMPANY_EMAIL_VERIFICATION_REQUIRED", "회사 이메일 인증 후 변경할 수 있습니다.", false),
 COMPANY_EMAIL_CODE_EXPIRED(HttpStatus.BAD_REQUEST, "COMMON_COMPANY_EMAIL_CODE_EXPIRED", "인증번호가 만료되었거나 시도 횟수를 초과했습니다. 다시 요청해 주세요.", false),
 COMPANY_EMAIL_CODE_INVALID(HttpStatus.BAD_REQUEST, "COMMON_COMPANY_EMAIL_CODE_INVALID", "인증번호가 올바르지 않습니다.", false),
 COMPANY_EMAIL_SEND_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "COMMON_COMPANY_EMAIL_SEND_LIMIT", "잠시 후 인증번호를 다시 요청해 주세요.", false);
 private final HttpStatus status;
 private final String code;
 private final String message;
 private final boolean retryable;
}
