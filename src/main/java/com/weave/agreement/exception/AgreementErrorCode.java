package com.weave.agreement.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * E파트(고객 협의 및 최종 합의) 업무 오류 코드 — E파트 소유.
 * 코드 형식: AGREEMENT_대상_상황, enum 상수 이름에 접두어를 붙인 값 (예: AGREEMENT_XXX_NOT_FOUND). 어느 파트에도 속하지 않는 오류는 GlobalErrorCode를 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum AgreementErrorCode implements ErrorCode {

    PROPOSAL_NOT_FOUND(HttpStatus.NOT_FOUND, "AGREEMENT_PROPOSAL_NOT_FOUND", "협의안을 찾을 수 없습니다.", false),
    PROPOSAL_ALREADY_DELIVERED(HttpStatus.CONFLICT, "AGREEMENT_PROPOSAL_ALREADY_DELIVERED", "전달된 협의안은 수정할 수 없습니다.", false),
    PROPOSAL_DRAFT_EXISTS(HttpStatus.CONFLICT, "AGREEMENT_PROPOSAL_DRAFT_EXISTS", "수정 가능한 최신 초안이 이미 존재합니다.", false),
    DELIVERY_NOT_FOUND(HttpStatus.NOT_FOUND, "AGREEMENT_DELIVERY_NOT_FOUND", "전달 이력을 찾을 수 없습니다.", false),
    APPROVAL_REQUIRED(HttpStatus.CONFLICT, "AGREEMENT_APPROVAL_REQUIRED", "승인 조건이 충족되지 않았습니다.", false),
    RESPONSE_DUPLICATE(HttpStatus.CONFLICT, "AGREEMENT_RESPONSE_DUPLICATE", "이미 최종 승인된 전달 건입니다.", false),
    INVALID_STATUS_TRANSITION(HttpStatus.CONFLICT, "AGREEMENT_INVALID_STATUS_TRANSITION", "허용되지 않는 상태 전이입니다.", false),
    AMOUNT_MISMATCH(HttpStatus.CONFLICT, "AGREEMENT_AMOUNT_MISMATCH", "합의 금액과 항목 합계가 일치하지 않습니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
