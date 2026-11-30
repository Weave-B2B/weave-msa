package com.weave.changerequest.auth;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.change.integration.ChangeProjectGateway;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.UUID;

/** 공통 요청자 제공 방식을 B의 기존 서버 요청 속성에 연결한다. */
@RequiredArgsConstructor
public class ChangeRequestAuthenticationInterceptor implements HandlerInterceptor {
    private static final String CONTROLLER_PACKAGE = "com.weave.changerequest.controller";
    private static final String ACTOR_ATTRIBUTE = "authenticatedCompanyMemberId";
    private final ObjectProvider<CurrentMemberProvider> memberProviders;
    private final ObjectProvider<ChangeProjectGateway> projectFacades;
    private final ObjectProvider<ChangeIdentityGateway> commonFacades;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        String controllerPackage = method.getBeanType().getPackageName();
        if (!controllerPackage.equals(CONTROLLER_PACKAGE)
                && !controllerPackage.startsWith(CONTROLLER_PACKAGE + ".")) {
            return true;
        }

        // 사전에 주입된 속성을 신뢰하지 않고 공통 제공자로 다시 결정한다.
        request.removeAttribute(ACTOR_ATTRIBUTE);
        var provider = memberProviders.getIfAvailable();
        if (provider == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        var member = provider.resolve(request)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.UNAUTHORIZED));

        var pathVariables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (!(pathVariables instanceof Map<?, ?> variables)
                || !(variables.get("projectId") instanceof String projectValue)) {
            // 프로젝트 경로가 없는 API(#124 워크스페이스 전체 목록)는 요청자만 연결하고, 프로젝트 권한은 서비스가 거른다
            request.setAttribute(ACTOR_ATTRIBUTE, member.companyMemberId());
            return true;
        }
        UUID projectId;
        try {
            projectId = UUID.fromString(projectValue);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "projectId: UUID 형식이어야 합니다.");
        }

        var projects = projectFacades.getIfAvailable();
        var common = commonFacades.getIfAvailable();
        if (projects == null || common == null) {
            throw new IllegalStateException("공통 인증 Facade가 등록되지 않았습니다.");
        }
        var project = projects.findMembershipContext(projectId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        if (!project.companyId().equals(member.companyId())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN,
                    "선택한 회사의 프로젝트가 아닙니다.");
        }
        common.assertProjectAccess(member.companyMemberId(), projectId);
        request.setAttribute(ACTOR_ATTRIBUTE, member.companyMemberId());
        return true;
    }
}
