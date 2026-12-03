package com.weave.common.dto;
/** 변경 가능 여부는 브라우저의 로그인 기록이 아니라 실제 저장된 계정 자격 증명으로 결정한다. */
public record PasswordSettingsResponse(String provider, boolean passwordChangeAllowed) {}
