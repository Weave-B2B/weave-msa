package com.weave.global.auth;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.StringUtils;

/** JWT의 사용자·세션과 요청 회사의 활성 멤버십으로 현재 사용자를 만든다. */
@RequiredArgsConstructor
public class JwtMemberProvider implements CurrentMemberProvider {
    static final String COMPANY_ID_HEADER = "X-Company-Id";
    private final MemberLookup memberLookup;

    @Override
    public Optional<CurrentMember> resolve(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication) || !authentication.isAuthenticated()) {
            return Optional.empty();
        }
        String companyHeader = request.getHeader(COMPANY_ID_HEADER);
        if (!StringUtils.hasText(companyHeader)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, COMPANY_ID_HEADER + ": 필수 헤더입니다.");
        }
        UUID companyId = parse(companyHeader, COMPANY_ID_HEADER);
        UUID userId;
        UUID sessionId;
        try {
            userId = UUID.fromString(jwtAuthentication.getToken().getSubject());
            sessionId = UUID.fromString(jwtAuthentication.getToken().getClaimAsString("sid"));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        MemberLookup.MemberLookupResult result = memberLookup.find(userId, sessionId, companyId);
        if (result.status() == MemberLookup.LookupStatus.INACTIVE_SESSION) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED, "세션이 만료되었거나 로그아웃되었습니다.");
        }
        if (result.status() == MemberLookup.LookupStatus.NOT_MEMBER) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "선택한 회사의 활성 구성원이 아닙니다.");
        }
        return Optional.of(new CurrentMember(userId, companyId, result.companyMemberId(), result.companyRole()));
    }

    private UUID parse(String value, String header) {
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, header + ": UUID 형식이어야 합니다.");
        }
    }
}
