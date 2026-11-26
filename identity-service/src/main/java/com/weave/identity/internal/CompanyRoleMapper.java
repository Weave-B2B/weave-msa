package com.weave.identity.internal;

import com.weave.global.auth.CompanyRole;
import java.util.Locale;

/** 모놀리스 JwtCurrentMemberProvider와 동일한 회사 역할 변환 규칙이다. */
public final class CompanyRoleMapper {
    private CompanyRoleMapper() {}

    public static CompanyRole map(String rawRole) {
        String role = rawRole == null ? "" : rawRole.trim().toUpperCase(Locale.ROOT);
        return switch (role) {
            case "OWNER", "ADMIN", "COMPANY_ADMIN" -> CompanyRole.ADMIN;
            case "PM", "PROJECT_MANAGER" -> CompanyRole.PM;
            case "" -> null;
            default -> CompanyRole.MEMBER;
        };
    }
}
