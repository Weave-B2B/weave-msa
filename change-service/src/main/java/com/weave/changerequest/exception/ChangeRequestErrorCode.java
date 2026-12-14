package com.weave.changerequest.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * B파트(변경 요청 접수 및 구조화) 업무 오류 코드 — B파트 소유.
 * 코드 형식: CR_대상_상황, enum 상수 이름에 접두어를 붙인 값 (예: CR_XXX_NOT_FOUND). 어느 파트에도 속하지 않는 오류는 GlobalErrorCode를 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum ChangeRequestErrorCode implements ErrorCode {

    EXTERNAL_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "CR_EXTERNAL_NOT_CONNECTED",
            "변경 처리 외부 서비스가 연결되지 않았습니다.", true),

    REVIEW_VERSION_OUTDATED(HttpStatus.CONFLICT, "CR_REVIEW_VERSION_OUTDATED",
            "현재 검토 버전이 변경되었습니다. 다시 조회해 주세요.", false),
    REVIEW_VERSION_NOT_FROZEN(HttpStatus.CONFLICT, "CR_REVIEW_VERSION_NOT_FROZEN",
            "수정 중인 검토 버전이 있습니다. 기존 버전을 사용해 주세요.", false),
    REVIEW_VERSION_FROZEN(HttpStatus.CONFLICT, "CR_REVIEW_VERSION_FROZEN",
            "동결된 검토 버전은 수정할 수 없습니다.", false),
    ITEMS_OUTDATED(HttpStatus.CONFLICT, "CR_ITEMS_OUTDATED",
            "항목 목록이 변경되었습니다. 다시 조회해 주세요.", false),
    QUESTIONS_OUTDATED(HttpStatus.CONFLICT, "CR_QUESTIONS_OUTDATED",
            "질문·답변 목록이 변경되었습니다. 다시 조회해 주세요.", false),
    USED_IN_PROPOSAL(HttpStatus.CONFLICT, "CR_USED_IN_PROPOSAL",
            "제안·합의에 쓰인 변경 요청은 기록을 지키기 위해 완전 삭제할 수 없습니다.", false),
    ANALYSIS_STARTED(HttpStatus.CONFLICT, "CR_ANALYSIS_STARTED",
            "AI 분석을 시작한 변경 요청은 제외할 수 없습니다.", false);


    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
