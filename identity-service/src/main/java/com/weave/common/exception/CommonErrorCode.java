package com.weave.common.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** G파트(인증·구성원·감사) 업무 오류 코드. */
@Getter
@RequiredArgsConstructor
public enum CommonErrorCode implements ErrorCode {
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_MEMBER_NOT_FOUND", "회사 구성원을 찾을 수 없습니다.", false),
    GOOGLE_ID_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "COMMON_GOOGLE_ID_TOKEN_INVALID", "Google 로그인 토큰이 유효하지 않습니다.", false),
    GOOGLE_EMAIL_NOT_VERIFIED(HttpStatus.UNAUTHORIZED, "COMMON_GOOGLE_EMAIL_NOT_VERIFIED", "Google 계정 이메일 인증이 확인되지 않았습니다.", false),
    GOOGLE_CLIENT_ID_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "COMMON_GOOGLE_CLIENT_ID_NOT_CONFIGURED", "Google 로그인 설정이 완료되지 않았습니다.", false),
    GOOGLE_IDENTITY_PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "COMMON_GOOGLE_IDENTITY_PROVIDER_UNAVAILABLE", "Google 인증 정보를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.", true),
    JWT_SIGNING_KEY_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "COMMON_JWT_SIGNING_KEY_NOT_CONFIGURED", "서비스 인증 토큰 설정이 완료되지 않았습니다.", false),
    JWT_CONFIGURATION_INVALID(HttpStatus.SERVICE_UNAVAILABLE, "COMMON_JWT_CONFIGURATION_INVALID", "서비스 인증 토큰 설정이 올바르지 않습니다.", false),
    AUTH_ACCOUNT_LINK_REQUIRED(HttpStatus.CONFLICT, "COMMON_AUTH_ACCOUNT_LINK_REQUIRED", "기존 계정으로 먼저 로그인해 주세요. 이메일·비밀번호 계정은 설정 > 개인 설정에서 Google 계정을 연결할 수 있습니다.", false),
    AUTH_GOOGLE_EMAIL_MISMATCH(HttpStatus.BAD_REQUEST, "COMMON_AUTH_GOOGLE_EMAIL_MISMATCH", "현재 계정과 같은 이메일의 Google 계정을 선택해 주세요.", false),
    AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED(HttpStatus.CONFLICT, "COMMON_AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED", "이미 연결된 Google 계정이 있습니다. 기존에 연결한 계정을 확인해 주세요.", false),
    AUTH_GOOGLE_LINK_NOT_ALLOWED(HttpStatus.CONFLICT, "COMMON_AUTH_GOOGLE_LINK_NOT_ALLOWED", "Google 계정 연결은 이메일·비밀번호 계정에서만 할 수 있습니다.", false),
    AUTH_ACCOUNT_WITHDRAWN(HttpStatus.UNAUTHORIZED, "COMMON_AUTH_ACCOUNT_WITHDRAWN", "탈퇴한 계정입니다. 다시 가입하면 새 계정으로 시작합니다.", false),
    AUTH_REAUTHENTICATION_REQUIRED(HttpStatus.BAD_REQUEST, "COMMON_AUTH_REAUTHENTICATION_REQUIRED", "현재 비밀번호 또는 Google 계정으로 본인 확인을 해 주세요.", false),
    AUTH_GOOGLE_REAUTH_MISMATCH(HttpStatus.FORBIDDEN, "COMMON_AUTH_GOOGLE_REAUTH_MISMATCH", "현재 로그인한 사용자에게 연결된 Google 계정을 선택해 주세요.", false),
    COMPANY_LAST_OWNER(HttpStatus.CONFLICT, "COMMON_COMPANY_LAST_OWNER", "회사의 유일한 소유자입니다. 다른 활성 구성원에게 소유권을 이전한 뒤 진행해 주세요.", false),
    COMPANY_MEMBER_LEFT(HttpStatus.CONFLICT, "COMMON_COMPANY_MEMBER_LEFT", "회사를 나간 구성원입니다. 다시 참여하려면 새로 초대해 주세요.", false),
    COMPANY_OWNERSHIP_TRANSFER_INVALID(HttpStatus.BAD_REQUEST, "COMMON_COMPANY_OWNERSHIP_TRANSFER_INVALID", "같은 회사의 다른 활성 구성원을 선택해 주세요.", false),
    AUTH_EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "COMMON_AUTH_EMAIL_ALREADY_REGISTERED", "이미 가입된 이메일입니다. 로그인하거나 기존 계정을 연결해 주세요.", false),
    AUTH_INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "COMMON_AUTH_INVALID_CREDENTIALS", "이메일 또는 비밀번호가 올바르지 않습니다.", false),
    AUTH_REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "COMMON_AUTH_REFRESH_TOKEN_INVALID", "토큰이 만료되었거나 유효하지 않습니다. 다시 로그인해 주세요.", false),
    AUTH_USER_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_AUTH_USER_NOT_FOUND", "로그인 사용자를 찾을 수 없습니다.", false),
    AUTH_EMAIL_VERIFICATION_COOLDOWN(HttpStatus.TOO_MANY_REQUESTS, "COMMON_AUTH_EMAIL_VERIFICATION_COOLDOWN", "인증 메일은 1분에 한 번만 보낼 수 있어요. 잠시 후 다시 시도해 주세요.", true),
    AUTH_EMAIL_VERIFICATION_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "COMMON_AUTH_EMAIL_VERIFICATION_LIMIT_EXCEEDED", "인증 메일을 너무 많이 요청했어요. 1시간 뒤에 다시 시도해 주세요.", true),
    AUTH_EMAIL_VERIFICATION_CODE_INVALID(HttpStatus.BAD_REQUEST, "COMMON_AUTH_EMAIL_VERIFICATION_CODE_INVALID", "인증번호가 올바르지 않아요. 다시 확인해 주세요.", false),
    AUTH_EMAIL_VERIFICATION_CODE_EXPIRED(HttpStatus.BAD_REQUEST, "COMMON_AUTH_EMAIL_VERIFICATION_CODE_EXPIRED", "인증번호가 만료되었거나 입력 횟수를 넘었어요. 인증 메일을 다시 받아 주세요.", false),
    AUTH_EMAIL_VERIFICATION_REQUIRED(HttpStatus.BAD_REQUEST, "COMMON_AUTH_EMAIL_VERIFICATION_REQUIRED", "이메일 인증이 만료되었거나 확인되지 않았어요. 이메일 인증부터 다시 진행해 주세요.", false),
    AUTH_PASSWORD_RESET_TOKEN_INVALID(HttpStatus.BAD_REQUEST, "COMMON_AUTH_PASSWORD_RESET_TOKEN_INVALID", "비밀번호 재설정 링크가 만료되었거나 이미 사용되었어요. 재설정 메일을 다시 받아 주세요.", false),
    MAIL_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "COMMON_MAIL_NOT_CONFIGURED", "메일 발송 설정이 완료되지 않았습니다.", false),
    MAIL_SEND_FAILED(HttpStatus.SERVICE_UNAVAILABLE, "COMMON_MAIL_SEND_FAILED", "메일을 보내지 못했어요. 잠시 후 다시 시도해 주세요.", true),
    INVITATION_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_INVITATION_NOT_FOUND", "수락할 수 있는 초대를 찾을 수 없습니다.", false),
    COMPANY_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_COMPANY_NOT_FOUND", "회사를 찾을 수 없습니다.", false),
    COMPANY_ACCESS_DENIED(HttpStatus.FORBIDDEN, "COMMON_COMPANY_ACCESS_DENIED", "해당 회사에 접근할 권한이 없습니다.", false),
    COMPANY_MEMBER_MANAGEMENT_FORBIDDEN(HttpStatus.FORBIDDEN, "COMMON_COMPANY_MEMBER_MANAGEMENT_FORBIDDEN", "회사 구성원을 관리할 권한이 없습니다.", false),
    COMPANY_MEMBER_ROLE_ASSIGNMENT_FORBIDDEN(HttpStatus.FORBIDDEN, "COMMON_COMPANY_MEMBER_ROLE_ASSIGNMENT_FORBIDDEN", "해당 역할을 부여할 권한이 없습니다.", false),
    COMPANY_MEMBER_READ_FORBIDDEN(HttpStatus.FORBIDDEN, "COMMON_COMPANY_MEMBER_READ_FORBIDDEN", "회사 구성원 목록을 조회할 권한이 없습니다.", false),
    COMPANY_MEMBER_EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "COMMON_COMPANY_MEMBER_EMAIL_ALREADY_EXISTS", "해당 회사에 동일한 이메일의 구성원 또는 초대가 존재합니다.", false),
    COMPANY_MEMBER_STATUS_INVALID(HttpStatus.BAD_REQUEST, "COMMON_COMPANY_MEMBER_STATUS_INVALID", "허용되지 않는 구성원 상태입니다.", false),
    ROLE_PERMISSION_UNKNOWN(HttpStatus.BAD_REQUEST, "COMMON_ROLE_PERMISSION_UNKNOWN", "정의되지 않은 역할입니다.", false),
    PROJECT_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_PROJECT_NOT_FOUND", "프로젝트를 찾을 수 없습니다.", false),
    PROJECT_MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_PROJECT_MEMBER_NOT_FOUND", "프로젝트 구성원을 찾을 수 없습니다.", false),
    PROJECT_MEMBER_ALREADY_EXISTS(HttpStatus.CONFLICT, "COMMON_PROJECT_MEMBER_ALREADY_EXISTS", "이미 해당 프로젝트에 등록된 구성원입니다.", false),
    PROJECT_MEMBER_NOT_ACTIVE(HttpStatus.CONFLICT, "COMMON_PROJECT_MEMBER_NOT_ACTIVE", "이미 제거된 프로젝트 구성원입니다.", false),
    PROJECT_MEMBER_COMPANY_MISMATCH(HttpStatus.BAD_REQUEST, "COMMON_PROJECT_MEMBER_COMPANY_MISMATCH", "프로젝트와 같은 회사에 속한 구성원만 추가할 수 있습니다.", false),
    PROJECT_MEMBER_TARGET_NOT_ACTIVE(HttpStatus.CONFLICT, "COMMON_PROJECT_MEMBER_TARGET_NOT_ACTIVE", "활성 상태인 회사 구성원만 프로젝트에 추가할 수 있습니다.", false),
    PROJECT_MEMBER_ACCESS_DENIED(HttpStatus.FORBIDDEN, "COMMON_PROJECT_MEMBER_ACCESS_DENIED", "프로젝트 구성원 조회 권한이 없습니다.", false),
    PROJECT_MEMBER_MANAGEMENT_FORBIDDEN(HttpStatus.FORBIDDEN, "COMMON_PROJECT_MEMBER_MANAGEMENT_FORBIDDEN", "프로젝트 구성원을 관리할 권한이 없습니다.", false),
    PROJECT_ROLE_INVALID(HttpStatus.BAD_REQUEST, "COMMON_PROJECT_ROLE_INVALID", "허용되지 않는 프로젝트 역할입니다.", false),
    AUDIT_READ_FORBIDDEN(HttpStatus.FORBIDDEN, "COMMON_AUDIT_READ_FORBIDDEN", "감사 이력을 조회할 권한이 없습니다.", false),
    EXTERNAL_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "COMMON_EXTERNAL_NOT_CONNECTED", "연결된 외부 서비스가 없습니다.", true);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
