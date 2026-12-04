package com.weave.integration.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum IntegrationErrorCode implements ErrorCode {

    NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "INTEGRATION_NOT_CONFIGURED",
            "외부 연동 기능이 설정되지 않았습니다.", false),
    OAUTH_STATE_INVALID(HttpStatus.BAD_REQUEST, "INTEGRATION_OAUTH_STATE_INVALID",
            "외부 계정 연결 요청이 만료되었거나 올바르지 않습니다. 다시 시도해 주세요.", false),
    OAUTH_CODE_INVALID(HttpStatus.BAD_REQUEST, "INTEGRATION_OAUTH_CODE_INVALID",
            "인증 코드를 확인하지 못했습니다. 다시 연결해 주세요.", false),
    OAUTH_NO_REFRESH_TOKEN(HttpStatus.BAD_REQUEST, "INTEGRATION_OAUTH_NO_REFRESH_TOKEN",
            "오프라인 접근 권한(refresh_token)을 받지 못했습니다. 다시 연결해 주세요.", false),
    CONNECTION_NOT_FOUND(HttpStatus.NOT_FOUND, "INTEGRATION_CONNECTION_NOT_FOUND",
            "연결된 외부 계정이 없습니다.", false),
    CONNECTION_EXPIRED(HttpStatus.UNAUTHORIZED, "INTEGRATION_CONNECTION_EXPIRED",
            "외부 계정 인증이 만료되었습니다. 다시 연결해 주세요.", false),
    MAPPING_NOT_FOUND(HttpStatus.NOT_FOUND, "INTEGRATION_MAPPING_NOT_FOUND",
            "프로젝트에 연결된 외부 프로젝트 매핑이 없습니다.", false),
    PROJECT_NOT_ALLOWED(HttpStatus.FORBIDDEN, "INTEGRATION_PROJECT_NOT_ALLOWED",
            "현재 프로젝트에 매핑되지 않은 외부 프로젝트입니다.", false),
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "INTEGRATION_INVALID_INPUT",
            "올바르지 않은 외부 연동 요청입니다.", false),
    EXTERNAL_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "INTEGRATION_EXTERNAL_UNAVAILABLE",
            "외부 서비스와 통신하지 못했습니다. 잠시 후 다시 시도해 주세요.", true);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
