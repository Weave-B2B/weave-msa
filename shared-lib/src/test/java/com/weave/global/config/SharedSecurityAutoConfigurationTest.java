package com.weave.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.weave.global.auth.CurrentMemberProvider;
import com.weave.global.auth.DevHeaderCurrentMemberProvider;
import com.weave.global.auth.MemberLookup;
import java.util.UUID;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfigurationSource;

class SharedSecurityAutoConfigurationTest {
    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    WebMvcAutoConfiguration.class,
                    RestClientAutoConfiguration.class,
                    com.weave.global.auth.IdentityMemberLookupAutoConfiguration.class,
                    SecurityAutoConfiguration.class,
                    OAuth2ResourceServerAutoConfiguration.class,
                    SharedSecurityAutoConfiguration.class))
            // CI는 SPRING_PROFILES_ACTIVE=local로 돈다. 프로필을 직접 정해 환경에 따라 결과가 바뀌지 않게 한다
            .withPropertyValues("spring.profiles.active=default",
                    "app.security.jwt.secret-base64=" + Base64.getEncoder().encodeToString(new byte[32]));

    @Test
    @DisplayName("MemberLookup이 없으면 현재 사용자 구현을 만들지 않고 공통 보안 체인·CORS를 쓴다")
    void noProviderWithoutMemberLookup() {
        runner.run(context -> {
            assertThat(context).doesNotHaveBean(CurrentMemberProvider.class);
            assertThat(context).hasBean("sharedSecurityFilterChain");
            assertThat(context).hasBean("corsConfigurationSource");
            assertThat(context.getBean("corsConfigurationSource", CorsConfigurationSource.class)
                    .getCorsConfiguration(new org.springframework.mock.web.MockHttpServletRequest()))
                    .hasFieldOrPropertyWithValue("allowedOrigins", java.util.List.of("http://localhost:5173", "http://localhost:3000"));
            assertThat(context).getBeans(SecurityFilterChain.class).hasSize(1);
        });
    }

    @Test
    @DisplayName("MemberLookup이 있으면 현재 사용자 구현을 하나 만든다")
    void registersProviderWithMemberLookup() {
        runner.withUserConfiguration(LookupConfiguration.class)
                .run(context -> assertThat(context).getBeans(CurrentMemberProvider.class).hasSize(1));
    }

    @Test
    @DisplayName("local에서는 JWT·개발용 헤더 조합 구현이 우선 선택된다")
    void localUsesPrimaryCombinedProvider() {
        runner.withPropertyValues("spring.profiles.active=local")
                .withUserConfiguration(LookupConfiguration.class, DevHeaderConfiguration.class)
                .run(context -> {
                    assertThat(context.getBeanProvider(CurrentMemberProvider.class).getIfAvailable())
                            .isSameAs(context.getBean("localMemberProvider"));
                    assertThat(context).getBeans(CurrentMemberProvider.class).hasSize(2);
                });
    }

    @Test
    @DisplayName("앱이 보안 빈을 직접 만들면 공통 빈은 빠진다 (루트 앱 상황)")
    void backsOffWhenAppDefinesSecurityBeans() {
        runner.withUserConfiguration(UserSecurityConfiguration.class)
                .run(context -> {
                    assertThat(context.getBean("userChain")).isInstanceOf(SecurityFilterChain.class);
                    assertThat(context).doesNotHaveBean("sharedSecurityFilterChain");
                    assertThat(context).doesNotHaveBean("sharedJwtDecoder");
                    assertThat(context).hasSingleBean(JwtDecoder.class);
                    // 이름이 같은 사용자 CORS 빈(루트 앱의 corsConfigurationSource)이 그대로 쓰인다
                    assertThat(context.getBean("corsConfigurationSource", CorsConfigurationSource.class)
                            .getCorsConfiguration(new org.springframework.mock.web.MockHttpServletRequest()))
                            .isNull();
                });
    }

    @Test
    @DisplayName("local에서 앱에 개발용 헤더 구현이 없으면 자동설정이 등록해 시작에 실패하지 않는다")
    void localRegistersDevHeaderProviderWhenAppHasNone() {
        runner.withPropertyValues("spring.profiles.active=local")
                .withUserConfiguration(LookupConfiguration.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(DevHeaderCurrentMemberProvider.class);
                    assertThat(context.getBeanProvider(CurrentMemberProvider.class).getIfAvailable())
                            .isSameAs(context.getBean("localMemberProvider"));
                });
    }

    @Test
    @DisplayName("identity base URL이 없거나 공백이면 HTTP MemberLookup을 등록하지 않는다")
    void noHttpLookupWithoutBaseUrl() {
        runner.run(context -> assertThat(context).doesNotHaveBean(MemberLookup.class));
        runner.withPropertyValues("app.identity.base-url=").run(context -> assertThat(context).doesNotHaveBean(MemberLookup.class));
        runner.withPropertyValues("app.identity.base-url=   ").run(context -> assertThat(context).doesNotHaveBean(MemberLookup.class));
    }

    @Test
    @DisplayName("identity base URL이 있으면 HTTP MemberLookup과 JWT provider를 등록한다")
    void registersHttpLookupAndProviderWithBaseUrl() {
        runner.withPropertyValues("app.identity.base-url=http://identity", "app.internal.service-token=secret")
                .run(context -> {
                    assertThat(context).hasSingleBean(com.weave.global.auth.HttpMemberLookup.class);
                    assertThat(context).hasSingleBean(CurrentMemberProvider.class);
                });
    }

    @Test
    @DisplayName("사용자 MemberLookup 빈이 있으면 HTTP 자동설정은 물러난다")
    void backsOffWithExistingLookup() {
        runner.withPropertyValues("app.identity.base-url=http://identity")
                .withUserConfiguration(LookupConfiguration.class)
                .run(context -> assertThat(context).doesNotHaveBean(com.weave.global.auth.HttpMemberLookup.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class LookupConfiguration {
        @Bean MemberLookup memberLookup() {
            return (user, session, company) -> new MemberLookup.MemberLookupResult(UUID.randomUUID(), com.weave.global.auth.CompanyRole.MEMBER);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("local")
    static class DevHeaderConfiguration {
        @Bean DevHeaderCurrentMemberProvider devHeaderCurrentMemberProvider() { return new DevHeaderCurrentMemberProvider(); }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserSecurityConfiguration {
        @Bean SecurityFilterChain userChain(org.springframework.security.config.annotation.web.builders.HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
        }
        @Bean JwtDecoder userDecoder() { return token -> null; }
        @Bean(name = "corsConfigurationSource")
        CorsConfigurationSource userCors() { return request -> null; }
    }
}
