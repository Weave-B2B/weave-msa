package com.weave.global.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.global.auth.DevHeaderCurrentMemberProvider;
import com.weave.global.auth.JwtMemberProvider;
import com.weave.global.auth.MemberLookup;
import com.weave.global.exception.ErrorResponse;
import com.weave.global.exception.GlobalErrorCode;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Primary;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.util.StringUtils;

/**
 * 서비스 모듈용 보안 자동설정이다.
 * 각 서비스 애플리케이션은 shared-lib를 의존하면서 자체 JwtSecurityConfiguration 빈을 가질 수 있으므로,
 * 자동설정으로 등록해 사용자 설정 이후 평가되게 하고 ConditionalOnMissingBean으로 루트 설정에 양보한다.
 * AutoConfiguration.imports에만 등록되어 component scan에는 포함되지 않는다.
 * 요청은 모놀리스와 같이 permitAll로 두고 CurrentMember resolver가 필요한 API에서 401을 반환한다.
 * 서비스가 자체 경로 규칙을 쓰려면 SecurityFilterChain 빈을 직접 정의하면 shared 체인이 back-off한다.
 */
@AutoConfiguration(before = {
        SecurityAutoConfiguration.class,
        OAuth2ResourceServerAutoConfiguration.class
})
public class SharedSecurityAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    SecurityFilterChain sharedSecurityFilterChain(HttpSecurity http,
                                                  @Qualifier("corsConfigurationSource") CorsConfigurationSource cors,
                                                  ObjectMapper objectMapper, JwtDecoder jwtDecoder,
                                                  BearerTokenResolver bearerTokenResolver) throws Exception {
        AuthenticationEntryPoint entryPoint = (request, response, exception) -> {
            response.setStatus(401);
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.setHeader("WWW-Authenticate", "Bearer");
            objectMapper.writeValue(response.getWriter(), ErrorResponse.of(
                    GlobalErrorCode.UNAUTHORIZED, GlobalErrorCode.UNAUTHORIZED.getMessage()));
        };
        http
                .cors(c -> c.configurationSource(cors))
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .oauth2ResourceServer(o -> o
                        .authenticationEntryPoint(entryPoint)
                        .bearerTokenResolver(bearerTokenResolver)
                        .jwt(jwt -> jwt.decoder(jwtDecoder)));
        return http.build();
    }

    /** 기본 Bearer 추출기. 서비스가 BearerTokenResolver 빈을 두면 해당 구현을 사용한다. */
    @Bean
    @ConditionalOnMissingBean
    BearerTokenResolver bearerTokenResolver() {
        return new DefaultBearerTokenResolver();
    }

    @Bean
    @ConditionalOnMissingBean
    JwtDecoder sharedJwtDecoder(@Value("${app.security.jwt.secret-base64:}") String value,
                                @Value("${app.security.jwt.jwk-set-uri:}") String jwkSetUri) {
        if ((value == null || value.isBlank()) && (jwkSetUri == null || jwkSetUri.isBlank())) {
            throw new IllegalStateException(
                    "app.security.jwt.secret-base64(APP_JWT_SECRET_BASE64) 또는 app.security.jwt.jwk-set-uri는 필수입니다.");
        }
        NimbusJwtDecoder hs = null;
        if (value != null && !value.isBlank()) {
          final byte[] bytes;
          try { bytes = Base64.getDecoder().decode(value); } catch (IllegalArgumentException e) { throw new IllegalStateException("JWT secret은 유효한 Base64여야 합니다.", e); }
          if (bytes.length < 32) throw new IllegalStateException("JWT secret은 Base64 디코딩 후 32바이트 이상이어야 합니다.");
          hs = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(bytes, "HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();
        }
        NimbusJwtDecoder rs = null;
        if (jwkSetUri != null && !jwkSetUri.isBlank()) {
            rs = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        }
        OAuth2TokenValidator<Jwt> claims = jwt -> {
            if (!"access".equals(jwt.getClaimAsString("token_type"))
                    || !StringUtils.hasText(jwt.getClaimAsString("sid"))) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "access 토큰의 필수 클레임이 없습니다.", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
        var validator = new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer("weave-backend"), claims);
        if (hs != null) hs.setJwtValidator(validator);
        if (rs != null) rs.setJwtValidator(validator);
        return new RoutingJwtDecoder(hs, rs);
    }

    @Bean
    @ConditionalOnMissingBean(name = "corsConfigurationSource")
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins:http://localhost:5173,http://localhost:3000}") String origins) {
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(Arrays.stream(origins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList());
        c.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        c.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-Company-Id"));
        c.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", c);
        return source;
    }

    @Bean
    @ConditionalOnBean(MemberLookup.class)
    @Profile("!local")
    CurrentMemberProvider jwtMemberProvider(MemberLookup lookup) {
        return new JwtMemberProvider(lookup);
    }

    /**
     * local 개발용 헤더(X-Dev-*) 구현. 앱이 컴포넌트 스캔으로 이미 등록했으면(메인 클래스가 com.weave) 그것을 쓰고,
     * 스캔에 걸리지 않는 앱(메인 클래스 패키지가 다르거나 필요한 것만 고른 테스트 앱)에는 여기서 등록한다.
     * localMemberProvider가 이 빈을 필수로 받으므로, local이면 항상 있게 한다.
     */
    @Bean
    @Profile("local")
    @ConditionalOnMissingBean
    DevHeaderCurrentMemberProvider devHeaderCurrentMemberProvider() {
        return new DevHeaderCurrentMemberProvider();
    }

    @Bean
    @ConditionalOnBean(MemberLookup.class)
    @Profile("local")
    @Primary
    CurrentMemberProvider localMemberProvider(MemberLookup lookup, DevHeaderCurrentMemberProvider dev) {
        JwtMemberProvider jwt = new JwtMemberProvider(lookup);
        return request -> jwt.resolve(request).or(() -> dev.resolve(request));
    }
}
