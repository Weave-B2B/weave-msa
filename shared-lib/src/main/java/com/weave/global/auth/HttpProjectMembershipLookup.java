package com.weave.global.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import com.weave.global.internalapi.RemoteBusinessException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Reads existing profile memberships using the caller's verified bearer token. */
public class HttpProjectMembershipLookup {
    private static final String CACHE_KEY = HttpProjectMembershipLookup.class.getName() + ".profile";
    private static final Set<String> PROJECT_ROLES = Set.of(
            "PM", "PROJECT_MANAGER", "APPROVER", "MEMBER", "DEVELOPER", "VIEWER");
    private final InternalApiClient client;

    public HttpProjectMembershipLookup(InternalApiClient client) {
        this.client = client;
    }

    public Optional<String> findRole(UUID memberId, UUID projectId) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        return findRole(memberId, projectId, attributes.getRequest());
    }

    public Optional<String> findRole(UUID memberId, UUID projectId, HttpServletRequest request) {
        JsonNode profile = profile(request);
        for (JsonNode company : profile.get("companies")) {
            if (!memberId.toString().equals(company.path("companyMemberId").asText())) continue;
            if (!"ACTIVE".equalsIgnoreCase(company.path("memberStatus").asText())) {
                throw new BusinessException(GlobalErrorCode.FORBIDDEN);
            }
            if (!company.path("projects").isArray()) throw unavailable();
            for (JsonNode project : company.get("projects")) {
                if (!projectId.toString().equals(project.path("projectId").asText())) continue;
                String role = project.path("projectRole").asText().toUpperCase(Locale.ROOT);
                if (!PROJECT_ROLES.contains(role)) throw unavailable();
                return Optional.of("PROJECT_MANAGER".equals(role) ? "PM" : role);
            }
            // This check does not grant access; existing business permissions still apply.
            return Optional.empty();
        }
        throw new BusinessException(GlobalErrorCode.FORBIDDEN);
    }

    public void assertNotReadOnly(UUID memberId, UUID projectId) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            // HTTP 요청 밖(서버 안의 비동기 작업): 사용자 토큰이 없으므로 행위자 ID로 identity에 묻는다
            assertNotReadOnlyByMember(memberId, projectId);
            return;
        }
        assertNotReadOnly(memberId, projectId, attributes.getRequest());
    }

    public void assertNotReadOnly(UUID memberId, UUID projectId, HttpServletRequest request) {
        if (!hasBearer(request) && isInternalServiceCall(request)) {
            // 서비스 내부 API(AI 서버 → 최종 승인 등)는 사용자 Bearer 없이 내부 토큰으로 들어온다.
            // 내부 토큰은 인터셉터가 이미 검증했으므로 행위자 ID로 identity에 읽기 전용 여부를 묻는다
            assertNotReadOnlyByMember(memberId, projectId);
            return;
        }
        if (findRole(memberId, projectId, request).filter("VIEWER"::equals).isPresent()) throw readOnly();
    }

    private void assertNotReadOnlyByMember(UUID memberId, UUID projectId) {
        if (memberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        client.postNoContent("/internal/v1/auth/project-permissions/check",
                java.util.Map.of("companyMemberId", memberId, "projectId", projectId, "permission", "WRITE"));
    }

    private static boolean hasBearer(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        return authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                && !authorization.substring(7).isBlank();
    }

    /** /internal/** 는 각 서비스의 내부 토큰 인터셉터가 지킨다. 그 밖의 경로에서 토큰이 없으면 지금처럼 401 */
    private static boolean isInternalServiceCall(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri != null && uri.startsWith("/internal/") && request.getHeader("X-Internal-Token") != null;
    }

    private JsonNode profile(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                || authorization.substring(7).isBlank()) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        Object cached = request.getAttribute(CACHE_KEY);
        if (cached instanceof JsonNode profile) return profile;
        JsonNode profile = client.getWithHeader("/api/v1/users/me", JsonNode.class,
                "Authorization", authorization);
        if (profile == null || !profile.path("companies").isArray()) throw unavailable();
        request.setAttribute(CACHE_KEY, profile);
        return profile;
    }

    private BusinessException unavailable() {
        return new BusinessException(GlobalErrorCode.SERVICE_UNAVAILABLE);
    }

    private BusinessException readOnly() {
        return new RemoteBusinessException(HttpStatus.FORBIDDEN, "COMMON_PROJECT_READ_ONLY",
                "읽기 전용 프로젝트에서는 변경할 수 없습니다.", false);
    }
}
