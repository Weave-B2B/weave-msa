package com.weave.mail.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * Gmail 자동 수집 오류 코드 (#111). 코드 형식: MAIL_대상_상황
 */
@Getter
@RequiredArgsConstructor
public enum MailErrorCode implements ErrorCode {

    GMAIL_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "MAIL_GMAIL_NOT_CONFIGURED",
            "Gmail 연동이 설정되지 않았습니다.", false),
    OAUTH_STATE_INVALID(HttpStatus.BAD_REQUEST, "MAIL_OAUTH_STATE_INVALID",
            "Gmail 연결 요청이 만료되었거나 올바르지 않습니다. 다시 시도해 주세요.", false),
    OAUTH_NO_REFRESH_TOKEN(HttpStatus.BAD_REQUEST, "MAIL_OAUTH_NO_REFRESH_TOKEN",
            "Gmail 오프라인 접근 권한을 받지 못했습니다. 다시 연결해 주세요.", false),
    OAUTH_SCOPE_UPGRADE_FAILED(HttpStatus.FORBIDDEN, "MAIL_OAUTH_SCOPE_UPGRADE_FAILED",
            "Gmail 추가 권한 또는 동일 계정을 확인하지 못했습니다. 기존 연결 정보는 유지됩니다.", false),
    OAUTH_READ_SCOPE_REQUIRED(HttpStatus.FORBIDDEN, "MAIL_OAUTH_READ_SCOPE_REQUIRED",
            "Gmail 읽기 권한을 허용해 주세요.", false),
    COMPOSE_SCOPE_REQUIRED(HttpStatus.FORBIDDEN, "MAIL_COMPOSE_SCOPE_REQUIRED",
            "Gmail 초안 작성 권한을 연결해 주세요.", false),
    CONNECTION_NOT_FOUND(HttpStatus.NOT_FOUND, "MAIL_CONNECTION_NOT_FOUND",
            "연결된 Gmail 계정이 없습니다.", false),
    CONNECTION_EXISTS(HttpStatus.CONFLICT, "MAIL_CONNECTION_EXISTS",
            "이미 다른 Gmail 계정이 연결되어 있습니다. 연결을 해제한 뒤 다시 시도해 주세요.", false),
    CONNECTION_OWNED_BY_OTHER(HttpStatus.CONFLICT, "MAIL_CONNECTION_OWNED_BY_OTHER",
            "이 Gmail 계정은 다른 구성원이 이미 연결했습니다.", false),
    CONNECTION_REVOKED(HttpStatus.CONFLICT, "MAIL_CONNECTION_REVOKED",
            "Gmail 접근 권한이 해제되었습니다. 다시 연결해 주세요.", false),
    SEND_IN_PROGRESS(HttpStatus.CONFLICT, "MAIL_SEND_IN_PROGRESS",
            "이미 메일을 발송 중입니다. 잠시 후 다시 확인해 주세요.", false),
    TODOS_PENDING(HttpStatus.CONFLICT, "MAIL_TODOS_PENDING",
            "답장 전에 끝나지 않은 할 일이 있습니다.", false),
    INVALID_RECIPIENT(HttpStatus.BAD_REQUEST, "MAIL_INVALID_RECIPIENT",
            "수신자 이메일 주소가 올바르지 않습니다.", false),
    GMAIL_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "MAIL_GMAIL_UNAVAILABLE",
            "Gmail 서버와 통신하지 못했습니다. 잠시 후 다시 시도해 주세요.", true);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
