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

    EXECUTION_NOT_FOUND(HttpStatus.NOT_FOUND, "BILLING_EXECUTION_NOT_FOUND", "실행 정보를 찾을 수 없습니다.", false),
    EXECUTION_NOT_ALLOWED(HttpStatus.CONFLICT, "BILLING_EXECUTION_NOT_ALLOWED", "작업 실행 조건이 충족되지 않았습니다.", false),
    INVALID_STATUS_TRANSITION(HttpStatus.CONFLICT, "BILLING_INVALID_STATUS_TRANSITION", "허용되지 않는 상태 전이입니다.", false),
    ACCEPTANCE_REQUIRED(HttpStatus.CONFLICT, "BILLING_ACCEPTANCE_REQUIRED", "고객 검수 완료가 필요합니다.", false),
    CONDITION_NOT_FOUND(HttpStatus.NOT_FOUND, "BILLING_CONDITION_NOT_FOUND", "청구 조건을 찾을 수 없습니다.", false),
    CANDIDATE_NOT_ELIGIBLE(HttpStatus.CONFLICT, "BILLING_CANDIDATE_NOT_ELIGIBLE", "청구 후보 생성 조건이 충족되지 않았습니다.", false),
    CANDIDATE_NOT_FOUND(HttpStatus.NOT_FOUND, "BILLING_CANDIDATE_NOT_FOUND", "청구 후보를 찾을 수 없습니다.", false),
    INVOICE_NOT_FOUND(HttpStatus.NOT_FOUND, "BILLING_INVOICE_NOT_FOUND", "청구서 초안을 찾을 수 없습니다.", false),
    INVOICE_ALREADY_ISSUED(HttpStatus.CONFLICT, "BILLING_INVOICE_ALREADY_ISSUED", "이미 발행된 청구서는 수정할 수 없습니다.", false),
    AMOUNT_EXCEEDED(HttpStatus.CONFLICT, "BILLING_AMOUNT_EXCEEDED", "누적 청구액이 최종 합의액을 초과합니다.", false),
    DUPLICATE_ISSUE(HttpStatus.CONFLICT, "BILLING_DUPLICATE_ISSUE", "중복 발행 요청입니다.", false),
    EXTERNAL_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "BILLING_EXTERNAL_NOT_CONNECTED", "다른 서비스와 아직 연결되지 않았습니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
