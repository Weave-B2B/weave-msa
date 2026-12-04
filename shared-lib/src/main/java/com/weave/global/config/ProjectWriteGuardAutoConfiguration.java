package com.weave.global.config;

import com.weave.global.auth.CurrentMemberProvider;
import com.weave.global.auth.HttpProjectMembershipLookup;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@AutoConfiguration
@ConditionalOnExpression("'${app.identity.base-url:}'.length() > 0")
public class ProjectWriteGuardAutoConfiguration implements WebMvcConfigurer {
    private final ObjectProvider<CurrentMemberProvider> members;
    private final HttpProjectMembershipLookup memberships;

    public ProjectWriteGuardAutoConfiguration(ObjectProvider<CurrentMemberProvider> members,
            @Value("${app.identity.base-url}") String url,
            @Value("${app.internal.service-token:}") String token) {
        this.members = members;
        this.memberships = new HttpProjectMembershipLookup(new InternalApiClient(
                url, token, Duration.ofSeconds(3), GlobalErrorCode.SERVICE_UNAVAILABLE));
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (!(handler instanceof HandlerMethod)
                        || Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())) return true;
                Object raw = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
                if (!(raw instanceof Map<?, ?> variables)) return true;
                Object id = variables.get("projectId");
                if (id == null && request.getRequestURI().startsWith("/api/v1/billing/projects/")) {
                    id = variables.get("id");
                }
                if (id == null) return true; // Initial project creation has no project ID.
                UUID projectId;
                try {
                    projectId = UUID.fromString(id.toString());
                } catch (IllegalArgumentException exception) {
                    throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
                }
                var actor = members.getObject().resolve(request)
                        .orElseThrow(() -> new BusinessException(GlobalErrorCode.UNAUTHORIZED));
                // These routes change only the caller's personal metadata, never project contents.
                Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                boolean personal = "/api/v1/projects/{projectId}/favorite".equals(pattern)
                        && Set.of("PUT", "DELETE").contains(request.getMethod())
                        || "/api/v1/projects/{projectId}/views".equals(pattern)
                        && "POST".equals(request.getMethod());
                if (personal) return true; // Controllers still enforce company/project read access.
                memberships.assertNotReadOnly(actor.companyMemberId(), projectId, request);
                return true;
            }
        }).addPathPatterns("/api/v1/projects/**", "/api/v1/billing/projects/**").order(-100);
    }
}
