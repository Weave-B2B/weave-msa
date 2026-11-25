package com.weave.global.auth;

import com.weave.common.entity.CompanyMember;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * JWT 기반 요청 사용자 (모든 프로필). local에서는 LocalCurrentMemberProvider가 JWT를 먼저 보고, 없으면 개발용 헤더를 쓴다.
 * Production request context resolver. The company selector is not an authority: the selected company
 * is always checked against the authenticated JWT subject and an ACTIVE company_member record.
 */
@Component
@RequiredArgsConstructor
public class JwtCurrentMemberProvider implements CurrentMemberProvider {

    /** Required company context for a user who belongs to more than one company. */
    public static final String COMPANY_ID_HEADER = "X-Company-Id";

    private final CompanyMemberRepository companyMemberRepository;

    @Override
    public Optional<CurrentMember> resolve(HttpServletRequest request) {
        UUID userId = authenticatedUserId();
        if (userId == null) {
            return Optional.empty();
        }

        String requestedCompanyId = request.getHeader(COMPANY_ID_HEADER);
        if (!StringUtils.hasText(requestedCompanyId)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    COMPANY_ID_HEADER + " 헤더로 회사 컨텍스트를 선택해야 합니다.");
        }
        UUID companyId = parseCompanyId(requestedCompanyId);
        CompanyMember member = companyMemberRepository
                .findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(companyId, userId, "ACTIVE")
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.FORBIDDEN,
                        "선택한 회사의 활성 구성원이 아닙니다."));

        return Optional.of(new CurrentMember(userId, companyId, member.getCompanyMemberId(), toCompanyRole(member)));
    }

    private UUID authenticatedUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (!(principal instanceof Jwt jwt)) {
            return null;
        }
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private UUID parseCompanyId(String rawCompanyId) {
        try {
            return UUID.fromString(rawCompanyId.trim());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    COMPANY_ID_HEADER + "는 UUID 형식이어야 합니다.");
        }
    }

    /**
     * G의 회사 역할 → A~F가 쓰는 CompanyRole.
     * OWNER·COMPANY_ADMIN은 ADMIN, PM은 PM, 그 밖의 역할(APPROVER·MEMBER 등)은 MEMBER로 본다.
     */
    private CompanyRole toCompanyRole(CompanyMember member) {
        String role = member.getMemberRole() == null ? "" : member.getMemberRole().trim().toUpperCase(java.util.Locale.ROOT);
        return switch (role) {
            case "OWNER", "ADMIN", "COMPANY_ADMIN" -> CompanyRole.ADMIN;
            case "PM", "PROJECT_MANAGER" -> CompanyRole.PM;
            case "" -> throw new BusinessException(GlobalErrorCode.FORBIDDEN, "구성원 역할이 유효하지 않습니다.");
            default -> CompanyRole.MEMBER;
        };
    }
}
