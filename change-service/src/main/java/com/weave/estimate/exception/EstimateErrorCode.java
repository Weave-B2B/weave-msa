package com.weave.estimate.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * D파트(영향 파악 및 내부 의사결정) 업무 오류 코드 — D파트 소유.
 * 코드 형식: ESTIMATE_대상_상황, enum 상수 이름에 접두어를 붙인 값 (예: ESTIMATE_XXX_NOT_FOUND). 어느 파트에도 속하지 않는 오류는 GlobalErrorCode를 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum EstimateErrorCode implements ErrorCode {

    EXTERNAL_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "ESTIMATE_EXTERNAL_NOT_CONNECTED",
            "견적 외부 서비스가 연결되지 않았습니다.", true),

    CALCULATION_CONFIRMATION_REQUIRED(HttpStatus.BAD_REQUEST, "ESTIMATE_CALCULATION_CONFIRMATION_REQUIRED",
            "계산 입력 오류: 계산 정책과 경비를 확정한 후 승인해주세요.", false),
    REVIEW_SNAPSHOT_STALE(HttpStatus.CONFLICT, "ESTIMATE_REVIEW_SNAPSHOT_STALE", "산정 결과가 변경되어 문서 갱신과 재검토가 필요합니다.", false),
    LINE_NOT_FOUND(HttpStatus.NOT_FOUND, "ESTIMATE_LINE_NOT_FOUND", "산정 라인을 찾을 수 없습니다.", false),
    LINE_ALREADY_CONFIRMED(HttpStatus.CONFLICT, "ESTIMATE_LINE_ALREADY_CONFIRMED", "이미 확정된 산정 라인은 수정할 수 없습니다.", false),
    LINE_ALREADY_EDITED_BY_PM(HttpStatus.CONFLICT, "ESTIMATE_LINE_ALREADY_EDITED_BY_PM", "PM이 수정한 산정 라인이 존재하여 Agent 3 산정 결과로 자동 덮어쓸 수 없습니다.", false),
    INVALID_EFFORT_MD(HttpStatus.BAD_REQUEST, "ESTIMATE_INVALID_EFFORT_MD", "공수(MD)는 0 이상이어야 하며 0.5 단위여야 합니다.", false),
    JOB_ROLE_NOT_FOUND(HttpStatus.NOT_FOUND, "ESTIMATE_JOB_ROLE_NOT_FOUND", "직무를 찾을 수 없습니다.", false),
    ROLE_RATE_NOT_FOUND(HttpStatus.NOT_FOUND, "ESTIMATE_ROLE_RATE_NOT_FOUND", "해당 직무의 적용 단가를 찾을 수 없습니다.", false),
    RATE_CARD_NOT_FOUND(HttpStatus.NOT_FOUND, "ESTIMATE_RATE_CARD_NOT_FOUND", "적용할 단가표 버전을 찾을 수 없습니다.", false),
    INTERNAL_APPROVAL_NOT_FOUND(HttpStatus.NOT_FOUND, "ESTIMATE_INTERNAL_APPROVAL_NOT_FOUND", "내부 승인을 찾을 수 없습니다.", false),
    INTERNAL_APPROVAL_ALREADY_EXISTS(HttpStatus.CONFLICT, "ESTIMATE_INTERNAL_APPROVAL_ALREADY_EXISTS", "해당 협의안에 대한 내부 승인이 이미 존재합니다.", false),
    PROPOSAL_NOT_MATCHED(HttpStatus.BAD_REQUEST, "ESTIMATE_PROPOSAL_NOT_MATCHED", "내부 승인과 협의안 버전이 일치하지 않습니다.", false),
    APPROVAL_CONTENT_MISMATCH(HttpStatus.CONFLICT, "ESTIMATE_APPROVAL_CONTENT_MISMATCH", "승인 당시의 협의안 문안과 일치하지 않습니다.", false),
    NOT_APPROVED(HttpStatus.CONFLICT, "ESTIMATE_NOT_APPROVED", "내부 승인 완료 후 고객에게 전달할 수 있습니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
