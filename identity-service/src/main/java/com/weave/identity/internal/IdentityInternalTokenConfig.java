package com.weave.identity.internal;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
/** identity 내부 API에만 서비스 간 토큰 인증을 적용한다. */
public class IdentityInternalTokenConfig implements WebMvcConfigurer {
    private final String token;
    public IdentityInternalTokenConfig(@Value("${app.internal.service-token:}") String token) { this.token = token; }
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new IdentityInternalTokenInterceptor(token)).addPathPatterns("/internal/v1/auth/**");
    }
}
