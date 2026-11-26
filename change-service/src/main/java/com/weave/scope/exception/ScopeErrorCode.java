package com.weave.scope.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * C파트(합의 근거 검색 및 범위 판단) 업무 오류 코드 — C파트 소유.
 * 코드 형식: SCOPE_대상_상황, enum 상수 이름에 접두어를 붙인 값 (예: SCOPE_XXX_NOT_FOUND). 어느 파트에도 속하지 않는 오류는 GlobalErrorCode를 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum ScopeErrorCode implements ErrorCode {

    EXTERNAL_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "SCOPE_EXTERNAL_NOT_CONNECTED",
            "범위 분석 외부 서비스가 연결되지 않았습니다.", true),

    // 근거 (item_evidence)
    EVIDENCE_NOT_FOUND(HttpStatus.NOT_FOUND, "SCOPE_EVIDENCE_NOT_FOUND", "근거를 찾을 수 없습니다.", false),
    EVIDENCE_IDS_DUPLICATED(HttpStatus.BAD_REQUEST, "SCOPE_EVIDENCE_IDS_DUPLICATED", "evidenceIds에 중복된 근거가 있습니다.", false),
    EVIDENCE_ITEM_MISMATCH(HttpStatus.BAD_REQUEST, "SCOPE_EVIDENCE_ITEM_MISMATCH", "다른 요청 항목의 근거는 선택할 수 없습니다.", false),
    EVIDENCE_EXCLUDED(HttpStatus.CONFLICT, "SCOPE_EVIDENCE_EXCLUDED", "제외된 근거는 선택할 수 없습니다.", false),
    EVIDENCE_ALREADY_EXCLUDED(HttpStatus.CONFLICT, "SCOPE_EVIDENCE_ALREADY_EXCLUDED", "이미 제외된 근거입니다.", false),
    EVIDENCE_DUPLICATE(HttpStatus.CONFLICT, "SCOPE_EVIDENCE_DUPLICATE", "같은 문서 청크의 근거가 이미 있습니다.", false),

    // 근거 검증 (A파트 문서 청크)
    CHUNK_NOT_FOUND(HttpStatus.NOT_FOUND, "SCOPE_CHUNK_NOT_FOUND", "문서 청크를 찾을 수 없습니다.", false),
    CHUNK_NOT_IN_BASELINE(HttpStatus.BAD_REQUEST, "SCOPE_CHUNK_NOT_IN_BASELINE", "현재 기준선에 포함된 문서의 청크가 아닙니다.", false),
    QUOTE_NOT_IN_CHUNK(HttpStatus.BAD_REQUEST, "SCOPE_QUOTE_NOT_IN_CHUNK", "인용문이 문서 청크 본문에 없습니다.", false),

    // AI 범위 분석 결과 (G파트 ai_analysis.result)
    ANALYSIS_RESULT_INVALID(HttpStatus.BAD_REQUEST, "SCOPE_ANALYSIS_RESULT_INVALID", "AI 분석 결과 형식이 올바르지 않습니다.", false),
    ANALYSIS_NOT_COMPLETED(HttpStatus.CONFLICT, "SCOPE_ANALYSIS_NOT_COMPLETED", "완료되지 않은 분석은 비교할 수 없습니다.", false),
    ANALYSIS_IN_PROGRESS(HttpStatus.CONFLICT, "SCOPE_ANALYSIS_IN_PROGRESS", "진행 중인 범위 분석이 있습니다. 끝난 뒤 다시 요청해 주세요.", false),
    REVIEW_NOT_STARTED(HttpStatus.CONFLICT, "SCOPE_REVIEW_NOT_STARTED", "검토를 시작하지 않은 변경 요청은 분석할 수 없습니다.", false),
    NO_FUNCTION_ITEMS(HttpStatus.CONFLICT, "SCOPE_NO_FUNCTION_ITEMS", "분석할 기능 항목이 없습니다.", false),

    // 검토 버전·요청 항목 (B파트)
    REVIEW_VERSION_FROZEN(HttpStatus.CONFLICT, "SCOPE_REVIEW_VERSION_FROZEN", "동결된 검토 버전은 수정할 수 없습니다.", false),
    REQUEST_ITEM_RETIRED(HttpStatus.CONFLICT, "SCOPE_REQUEST_ITEM_RETIRED", "제외된 요청 항목은 판단이나 근거를 바꿀 수 없습니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
