package com.weave.changerequest.config;

import com.weave.changerequest.auth.ChangeRequestAuthenticationInterceptor;
import com.weave.common.facade.CommonFacade;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.project.facade.ProjectFacade;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 공통 인증 제공자를 재사용하되 B 컨트롤러에만 요청자 연결을 적용한다. */
@Configuration
@RequiredArgsConstructor
public class ChangeRequestWebConfig implements WebMvcConfigurer {
    private final ObjectProvider<CurrentMemberProvider> memberProviders;
    private final ObjectProvider<ProjectFacade> projectFacades;
    private final ObjectProvider<CommonFacade> commonFacades;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ChangeRequestAuthenticationInterceptor(
                memberProviders, projectFacades, commonFacades
        )).addPathPatterns("/api/v1/**");
    }
}
