package com.weave.global.auth;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Optional;
import java.util.UUID;

/**
 * 개발용 인증 (local 프로필 전용).
 * X-Dev-Company-Id / X-Dev-Member-Id / X-Dev-Member-Role 헤더로 요청한 사람을 만든다.
 * X-Dev-User-Id는 선택 헤더이며, 없으면 userId는 null이다.
 * 로그인이 완성되면 Authorization: Bearer 토큰 기반 구현으로 교체한다.
 */
@Component
@Profile("local")
public class DevHeaderCurrentMemberProvider implements CurrentMemberProvider {

    static final String COMPANY_ID = "X-Dev-Company-Id";
    static final String MEMBER_ID = "X-Dev-Member-Id";
    static final String MEMBER_ROLE = "X-Dev-Member-Role";
    static final String USER_ID = "X-Dev-User-Id";

    @Override
    public Optional<CurrentMember> resolve(HttpServletRequest request) {
        String companyId = request.getHeader(COMPANY_ID);
        String memberId = request.getHeader(MEMBER_ID);
        String role = request.getHeader(MEMBER_ROLE);
        if (!StringUtils.hasText(companyId) || !StringUtils.hasText(memberId) || !StringUtils.hasText(role)) {
            return Optional.empty();
        }
        String userId = request.getHeader(USER_ID);
        return Optional.of(new CurrentMember(
                StringUtils.hasText(userId) ? parseUuid(USER_ID, userId) : null,
                parseUuid(COMPANY_ID, companyId),
                parseUuid(MEMBER_ID, memberId),
                parseRole(role)));
    }

    private UUID parseUuid(String header, String value) {
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, header + ": UUID 형식이어야 합니다.");
        }
    }

    private CompanyRole parseRole(String value) {
        try {
            return CompanyRole.valueOf(value.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, MEMBER_ROLE + ": ADMIN, PM, MEMBER 중 하나여야 합니다.");
        }
    }
}
