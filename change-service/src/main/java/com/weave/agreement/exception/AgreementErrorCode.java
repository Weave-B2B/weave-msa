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

    PROPOSAL_PDF_STALE(HttpStatus.CONFLICT, "AGREEMENT_PROPOSAL_PDF_STALE", "최신 산정을 견적서에 반영한 뒤 다시 확인해 주세요.", false),
    PROPOSAL_PDF_INCOMPLETE(HttpStatus.BAD_REQUEST, "AGREEMENT_PROPOSAL_PDF_INCOMPLETE", "청구 과업, 수신자 또는 견적 유효기간을 확인해 주세요.", false),
    PROPOSAL_NOT_FOUND(HttpStatus.BAD_REQUEST, "AGREEMENT_PROPOSAL_NOT_FOUND", "협의안을 찾을 수 없습니다.", false),
    PROPOSAL_ALREADY_DELIVERED(HttpStatus.BAD_REQUEST, "AGREEMENT_PROPOSAL_ALREADY_DELIVERED", "전달된 협의안은 수정할 수 없습니다.", false),
    PROPOSAL_DRAFT_EXISTS(HttpStatus.BAD_REQUEST, "AGREEMENT_PROPOSAL_DRAFT_EXISTS", "수정 가능한 최신 초안이 이미 존재합니다.", false),
    REVIEW_NOT_FROZEN(HttpStatus.BAD_REQUEST, "AGREEMENT_REVIEW_NOT_FROZEN", "동결된 검토 버전으로만 협의안을 만들 수 있습니다.", false),
    REVIEW_NOT_CURRENT(HttpStatus.BAD_REQUEST, "AGREEMENT_REVIEW_NOT_CURRENT", "현재 최신 검토 버전으로만 협의안을 만들 수 있습니다.", false),
    SCOPE_JUDGMENT_REQUIRED(HttpStatus.BAD_REQUEST, "AGREEMENT_SCOPE_JUDGMENT_REQUIRED", "모든 변경 항목의 PM 범위 판단이 확정되어야 합니다.", false),
    SCOPE_JUDGMENT_UNCLEAR(HttpStatus.BAD_REQUEST, "AGREEMENT_SCOPE_JUDGMENT_UNCLEAR", "판단 보류 항목이 있어 협의안을 만들 수 없습니다.", false),
    DELIVERY_NOT_FOUND(HttpStatus.BAD_REQUEST, "AGREEMENT_DELIVERY_NOT_FOUND", "전달 이력을 찾을 수 없습니다.", false),
    APPROVAL_REQUIRED(HttpStatus.BAD_REQUEST, "AGREEMENT_APPROVAL_REQUIRED", "승인 조건이 충족되지 않았습니다.", false),
    RESPONSE_DUPLICATE(HttpStatus.BAD_REQUEST, "AGREEMENT_RESPONSE_DUPLICATE", "이미 최종 승인된 전달 건입니다.", false),
    INVALID_STATUS_TRANSITION(HttpStatus.BAD_REQUEST, "AGREEMENT_INVALID_STATUS_TRANSITION", "허용되지 않는 상태 전이입니다.", false),
    AMOUNT_MISMATCH(HttpStatus.BAD_REQUEST, "AGREEMENT_AMOUNT_MISMATCH", "합의 금액과 항목 합계가 일치하지 않습니다.", false),
    ITEM_ALREADY_FINALIZED(HttpStatus.BAD_REQUEST, "AGREEMENT_ITEM_ALREADY_FINALIZED", "이미 최종 합의된 변경 항목입니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
