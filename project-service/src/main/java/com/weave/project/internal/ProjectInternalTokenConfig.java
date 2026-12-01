package com.weave.project.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class ProjectInternalTokenConfig implements WebMvcConfigurer {
    private final String token;

    public ProjectInternalTokenConfig(@Value("${app.internal.service-token:}") String token) {
        this.token = token;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ProjectInternalTokenInterceptor(token)).addPathPatterns(
                "/internal/v1/projects/**", "/internal/v1/rate-cards/**", "/internal/v1/baselines/**",
                "/internal/v1/document-versions/**", "/internal/v1/document-reviews/**");
    }
}
