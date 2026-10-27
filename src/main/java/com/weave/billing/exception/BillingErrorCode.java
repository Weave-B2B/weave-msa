package com.weave.billing.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * F파트(실행·검수·청구) 업무 오류 코드 — F파트 소유.
 * 코드 형식: BILLING_대상_상황, enum 상수 이름에 접두어를 붙인 값 (예: BILLING_XXX_NOT_FOUND). 어느 파트에도 속하지 않는 오류는 GlobalErrorCode를 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum BillingErrorCode implements ErrorCode {

    ; // TODO: 오류 코드 추가

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
