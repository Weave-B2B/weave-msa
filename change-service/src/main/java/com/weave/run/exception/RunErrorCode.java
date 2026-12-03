package com.weave.run.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * Run 상태 관리 업무 오류 코드. 코드 형식: RUN_상수이름.
 * 같은 409라도 AI Server는 HTTP 상태가 아니라 code로 구분한다.
 */
@Getter
@RequiredArgsConstructor
public enum RunErrorCode implements ErrorCode {

    EXTERNAL_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "RUN_EXTERNAL_NOT_CONNECTED",
            "실행 외부 서비스가 연결되지 않았습니다.", true),

    NOT_FOUND(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND", "Run을 찾을 수 없습니다.", false),
    RESULT_NOT_FOUND(HttpStatus.NOT_FOUND, "RUN_RESULT_NOT_FOUND", "결과를 찾을 수 없습니다.", false),
    INPUT_NOT_FOUND(HttpStatus.NOT_FOUND, "RUN_INPUT_NOT_FOUND", "Run 입력을 찾을 수 없습니다.", false),
    STATE_REVISION_CONFLICT(HttpStatus.CONFLICT, "RUN_STATE_REVISION_CONFLICT", "state_revision이 일치하지 않습니다.", false),
    OPERATION_CONFLICT(HttpStatus.CONFLICT, "RUN_OPERATION_CONFLICT", "같은 operation_id가 다른 요청에 사용되었습니다.", false),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "RUN_INVALID_STATE_TRANSITION", "허용되지 않는 상태 전환입니다.", false),
    RESULT_ID_CONFLICT(HttpStatus.CONFLICT, "RUN_RESULT_ID_CONFLICT", "이미 사용된 result_id입니다.", false),
    CHANGE_REQUEST_DELETED(HttpStatus.CONFLICT, "RUN_CHANGE_REQUEST_DELETED", "휴지통에 있는 변경 요청의 실행은 바꿀 수 없습니다.", false),
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "RUN_PAYLOAD_TOO_LARGE", "result_payload가 허용 크기를 넘었습니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
