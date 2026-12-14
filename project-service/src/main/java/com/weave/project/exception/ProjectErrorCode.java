package com.weave.project.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * A파트(프로젝트 및 계약 기준선) 업무 오류 코드 — A파트 소유.
 * 모든 업무 오류는 HTTP 400으로 응답하고 code로 구분한다.
 * 코드 형식: PROJECT_대상_상황, enum 상수 이름에 접두어를 붙인 값 (예: PROJECT_XXX_NOT_FOUND). 어느 파트에도 속하지 않는 오류는 GlobalErrorCode를 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum ProjectErrorCode implements ErrorCode {

    // 프로젝트
    NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_NOT_FOUND", "프로젝트를 찾을 수 없습니다.", false),
    CURRENCY_CHANGE_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "PROJECT_CURRENCY_CHANGE_NOT_ALLOWED", "준비 중인 프로젝트만 통화를 바꿀 수 있습니다.", false),

    // 파일
    FILE_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_FILE_NOT_FOUND", "파일을 찾을 수 없습니다.", false),
    FILE_NOT_UPLOADED(HttpStatus.BAD_REQUEST, "PROJECT_FILE_NOT_UPLOADED", "업로드가 완료되지 않은 파일입니다.", false),
    FILE_UPLOAD_MISMATCH(HttpStatus.BAD_REQUEST, "PROJECT_FILE_UPLOAD_MISMATCH", "저장소에 파일이 없거나 크기가 요청한 값과 다릅니다.", true),
    FILE_TYPE_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "PROJECT_FILE_TYPE_NOT_ALLOWED", "PDF 파일만 올릴 수 있습니다.", false),
    FILE_PROJECT_MISMATCH(HttpStatus.BAD_REQUEST, "PROJECT_FILE_PROJECT_MISMATCH", "다른 프로젝트의 파일입니다.", false),
    FILE_PURPOSE_MISMATCH(HttpStatus.BAD_REQUEST, "PROJECT_FILE_PURPOSE_MISMATCH", "용도가 맞지 않는 파일입니다.", false),

    // 직무·단가표
    JOB_ROLE_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_JOB_ROLE_NOT_FOUND", "직무를 찾을 수 없습니다.", false),
    JOB_ROLE_NOT_IN_PROJECT(HttpStatus.BAD_REQUEST, "PROJECT_JOB_ROLE_NOT_IN_PROJECT", "프로젝트 회사의 직무가 아닙니다.", false),
    JOB_ROLE_CODE_DUPLICATED(HttpStatus.BAD_REQUEST, "PROJECT_JOB_ROLE_CODE_DUPLICATED", "이미 등록된 직무 코드입니다.", false),
    RATE_CARD_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_RATE_CARD_NOT_FOUND", "단가표를 찾을 수 없습니다.", false),
    RATE_CARD_ROLE_DUPLICATED(HttpStatus.BAD_REQUEST, "PROJECT_RATE_CARD_ROLE_DUPLICATED", "같은 직무가 두 번 들어 있습니다.", false),
    RATE_CARD_ROLE_MISSING(HttpStatus.BAD_REQUEST, "PROJECT_RATE_CARD_ROLE_MISSING", "PM, UX, FE, BE, QA 직무 단가가 모두 있어야 합니다.", false),
    RATE_CARD_CURRENCY_MISMATCH(HttpStatus.BAD_REQUEST, "PROJECT_RATE_CARD_CURRENCY_MISMATCH", "단가표 통화가 프로젝트 통화와 다릅니다.", false),
    RATE_CARD_UNIT_MISMATCH(HttpStatus.BAD_REQUEST, "PROJECT_RATE_CARD_UNIT_MISMATCH", "회사 표준과 프로젝트 특약의 통화 또는 1MD 시간이 다릅니다.", false),
    RATE_CARD_IMPORT_INVALID(HttpStatus.BAD_REQUEST, "PROJECT_RATE_CARD_IMPORT_INVALID", "엑셀 단가표를 등록할 수 없습니다.", false),
    RATE_CARD_IMPORT_CONFLICT(HttpStatus.CONFLICT, "PROJECT_RATE_CARD_IMPORT_CONFLICT", "미리보기 이후 현재 단가표 또는 요청 상태가 변경되었습니다. 다시 확인해 주세요.", false),
    RATE_CARD_IMPORT_SOURCE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "PROJECT_RATE_CARD_IMPORT_SOURCE_UNAVAILABLE", "원본 엑셀 파일을 읽지 못했습니다. 잠시 후 다시 시도해 주세요.", true),

    // 문서·버전
    DOCUMENT_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_NOT_FOUND", "문서를 찾을 수 없습니다.", false),
    DOCUMENT_VERSION_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_VERSION_NOT_FOUND", "문서 버전을 찾을 수 없습니다.", false),
    DOCUMENT_VERSION_IN_BASELINE(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_VERSION_IN_BASELINE", "기준선에 들어간 버전은 초안으로 되돌릴 수 없습니다.", false),

    // 기준선
    BASELINE_DELETE_BLOCKED(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_DELETE_BLOCKED", "이 기준선은 삭제할 수 없습니다.", false),
    BASELINE_USAGE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "PROJECT_BASELINE_USAGE_UNAVAILABLE", "지금은 이 기준선이 변경 판단·합의의 근거로 쓰였는지 확인할 수 없어 삭제하지 않았어요. 잠시 뒤 다시 시도해 주세요.", true),
    BASELINE_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_NOT_FOUND", "기준선을 찾을 수 없습니다.", false),
    BASELINE_OUTDATED(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_OUTDATED", "그 사이 현재 기준선이 바뀌었습니다. 최신 기준선으로 다시 시도해 주세요.", false),
    BASELINE_DUPLICATE_DOCUMENT(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_DUPLICATE_DOCUMENT", "한 문서의 버전은 기준선에 하나만 넣을 수 있습니다.", false),
    BASELINE_DOCUMENT_NOT_APPROVED(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_DOCUMENT_NOT_APPROVED", "승인된 문서 버전만 기준선에 넣을 수 있습니다.", false),
    BASELINE_NOT_CURRENT(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_NOT_CURRENT", "현재 기준선만 바꿀 수 있습니다.", false),
    BASELINE_EMPTY(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_EMPTY", "기준선에 넣을 문서를 하나 이상 골라 주세요.", false),
    BASELINE_DOCUMENT_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_DOCUMENT_NOT_FOUND", "기준선에 들어 있지 않은 문서입니다.", false),
    DOCUMENT_USED_IN_BASELINE_HISTORY(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_USED_IN_BASELINE_HISTORY", "과거 기준선에 쓰인 문서는 기록을 지키기 위해 완전 삭제할 수 없습니다.", false),
    DOCUMENT_DUPLICATE_FILE(HttpStatus.CONFLICT, "PROJECT_DOCUMENT_DUPLICATE_FILE", "같은 파일이 이미 올라가 있습니다.", false),
    DOCUMENT_VERSION_MOVE_IN_BASELINE(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_VERSION_MOVE_IN_BASELINE", "기준선에 들어간 버전은 옮길 수 없습니다. 기준선에서 먼저 빼 주세요.", false),
    DOCUMENT_VERSION_MOVE_INVALID(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_VERSION_MOVE_INVALID", "같은 문서나 종류가 다른 자료(일정·공수 자료와 문서)로는 옮길 수 없습니다.", false),
    DOCUMENT_TYPE_CHANGE_IN_BASELINE(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_TYPE_CHANGE_IN_BASELINE", "기준선에 들어간 적이 있는 문서는 종류를 바꿀 수 없습니다. 문서명만 고칠 수 있어요.", false),
    DOCUMENT_SUBTYPE_MISMATCH(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_SUBTYPE_MISMATCH", "세부 유형과 문서 유형이 맞지 않습니다.", false),
    BASELINE_ROLE_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_ROLE_NOT_ALLOWED", "회의·보고·참고 문서는 참고용으로만 기준선에 넣을 수 있습니다.", false),
    DOCUMENT_IN_CURRENT_BASELINE(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_IN_CURRENT_BASELINE", "현재 기준선에 포함된 문서는 삭제할 수 없습니다. 기준선에서 먼저 빼 주세요.", false),
    BASELINE_DOCUMENT_NOT_READY(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_DOCUMENT_NOT_READY", "색인이 완료된 문서만 기준선에 넣을 수 있습니다. 색인 완료 후 다시 시도해 주세요.", false),
    BASELINE_DOCUMENT_EXTRACTION_FAILED(HttpStatus.BAD_REQUEST, "PROJECT_BASELINE_DOCUMENT_EXTRACTION_FAILED", "내용 추출에 실패한 문서는 기준선에 넣을 수 없습니다. 다시 색인하거나 새 버전을 등록해 주세요.", false),
    // 문서 검토 (#127)
    DOCUMENT_REVIEW_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_REVIEW_NOT_FOUND", "문서 검토를 찾을 수 없습니다.", false),
    DOCUMENT_REVIEW_TARGET_INVALID(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_REVIEW_TARGET_INVALID", "검토할 문서 버전을 1개 이상, 중복 없이 골라 주세요.", false),
    DOCUMENT_REVIEW_LIMIT_EXCEEDED(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_REVIEW_LIMIT_EXCEEDED", "한 번에 문서 10개, 200쪽까지 검토할 수 있습니다.", false),
    DOCUMENT_REVIEW_ALREADY_RUNNING(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_REVIEW_ALREADY_RUNNING", "같은 문서 조합의 검토가 이미 진행 중입니다.", true),
    DOCUMENT_REVIEW_NOT_PROCESSED(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_REVIEW_NOT_PROCESSED", "색인이 끝나지 않은 문서 버전이 있습니다.", true),
    DOCUMENT_REVIEW_FINDING_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_DOCUMENT_REVIEW_FINDING_NOT_FOUND", "문제 후보를 찾을 수 없습니다.", false),
    // 청크
    CHUNK_POSITION_INVALID(HttpStatus.BAD_REQUEST, "PROJECT_CHUNK_POSITION_INVALID", "끝 위치는 시작 위치와 같거나 뒤여야 합니다.", false),

    // 색인
    PROCESSING_NOT_STOPPABLE(HttpStatus.BAD_REQUEST, "PROJECT_PROCESSING_NOT_STOPPABLE", "추출 대기 중인 문서만 중단할 수 있습니다.", false),
    PROCESSING_NOT_RETRYABLE(HttpStatus.BAD_REQUEST, "PROJECT_PROCESSING_NOT_RETRYABLE", "재시도할 수 없는 색인 상태입니다.", false),
    INGEST_MANIFEST_INVALID(HttpStatus.BAD_REQUEST, "PROJECT_INGEST_MANIFEST_INVALID", "색인 결과 파일(manifest)이 올바르지 않습니다.", false),
    INGEST_MANIFEST_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "PROJECT_INGEST_MANIFEST_UNAVAILABLE", "색인 결과 파일(manifest)을 읽지 못했습니다. 잠시 후 다시 보내 주세요.", true),
    EXTERNAL_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "PROJECT_EXTERNAL_NOT_CONNECTED", "연결된 외부 서비스가 없습니다.", true),

    // 작업 일정
    SCHEDULE_ITEM_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROJECT_SCHEDULE_ITEM_NOT_FOUND", "일정을 찾을 수 없습니다.", false),
    SCHEDULE_ITEM_PERIOD_INVALID(HttpStatus.BAD_REQUEST, "PROJECT_SCHEDULE_ITEM_PERIOD_INVALID", "종료일은 시작일과 같거나 뒤여야 합니다.", false),
    SCHEDULE_ITEM_LIMIT_EXCEEDED(HttpStatus.BAD_REQUEST, "PROJECT_SCHEDULE_ITEM_LIMIT_EXCEEDED", "일정은 프로젝트당 500개까지 등록할 수 있습니다.", false);
    

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
