package com.weave.run.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableConfigurationProperties(InternalRunProperties.class)
public class InternalRunWebConfig implements WebMvcConfigurer {

    private final InternalRunProperties properties;

    public InternalRunWebConfig(InternalRunProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new InternalServiceTokenInterceptor(properties.serviceToken()))
                .addPathPatterns("/internal/**");
    }
}
