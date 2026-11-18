package com.weave.common.service;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.nio.charset.StandardCharsets;

/** 이메일 계정 비밀번호 규칙 (가입·재설정 공통). 길이 하한(12자)은 요청 DTO의 @Size로 검사한다. */
final class PasswordPolicy {

    private PasswordPolicy() { }

    static void validate(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72
                || !password.matches(".*[A-Za-z].*")
                || !password.matches(".*\\d.*")
                || !password.matches(".*[^A-Za-z0-9].*")) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "비밀번호는 영문·숫자·특수문자를 각각 포함해야 하며 UTF-8 기준 72바이트 이하여야 합니다.");
        }
    }
}
