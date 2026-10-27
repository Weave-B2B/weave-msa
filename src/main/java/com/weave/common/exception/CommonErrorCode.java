package com.weave.common.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * G파트(공통: 인증·회사/구성원·AI 분석) 업무 오류 코드 — G파트 소유.
 * 코드 형식: COMMON_대상_상황, enum 상수 이름에 접두어를 붙인 값 (예: COMMON_XXX_NOT_FOUND). 어느 파트에도 속하지 않는 오류는 GlobalErrorCode를 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum CommonErrorCode implements ErrorCode {

    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_MEMBER_NOT_FOUND", "회사 멤버를 찾을 수 없습니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
