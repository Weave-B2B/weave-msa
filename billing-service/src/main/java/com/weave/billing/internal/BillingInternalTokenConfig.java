package com.weave.billing.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class BillingInternalTokenConfig implements WebMvcConfigurer {
    private final String token;

    public BillingInternalTokenConfig(@Value("${app.internal.service-token:}") String token) {
        this.token = token;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new BillingInternalTokenInterceptor(token))
                .addPathPatterns("/internal/v1/billing/**");
    }
}
