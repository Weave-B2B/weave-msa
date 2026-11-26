package com.weave.common.security;

import com.weave.common.entity.AuthSession;
import com.weave.common.repository.AuthSessionRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.security.PublicKey;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import com.weave.identity.jwt.JwtSigningKeys;
import com.weave.identity.jwt.RoutingJwtDecoder;

@Configuration
public class JwtSecurityConfiguration implements WebMvcConfigurer {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                             CorsConfigurationSource corsConfigurationSource) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/google", "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout",
                                "/api/v1/auth/email-verifications", "/api/v1/auth/email-verifications/confirm",
                                "/api/v1/auth/password-resets", "/api/v1/auth/password-resets/confirm").permitAll()
                        // 다른 파트 API는 아직 각 컨트롤러의 인증 계약(request attribute)을 사용한다.
                        // G 인증을 전역으로 강제하면 그 계약을 사용하는 기존 API가 SecurityFilterChain에서
                        // 먼저 403으로 차단되므로, G가 소유한 엔드포인트만 JWT를 요구한다.
                        // 온보딩: 워크스페이스 생성, 내 초대 목록·수락
                        .requestMatchers(HttpMethod.POST, "/api/v1/companies").authenticated()
                        .requestMatchers("/api/v1/users/me/**").authenticated()
                        .requestMatchers("/api/v1/users/me", "/api/v1/companies/*/members", "/api/v1/companies/*/audit-events/**",
                                "/api/v1/projects/*/members/**", "/api/v1/roles/*/permissions").authenticated()
                        .anyRequest().permitAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    JwtDecoder jwtDecoder(@Value("${app.security.jwt.secret-base64:}") String secretBase64,
                          @Value("${app.security.jwt.rsa.private-key:}") String privateKey,
                          @Value("${app.security.jwt.rsa.key-id:}") String keyId,
                          @Value("${app.security.jwt.rsa.previous-public-keys:}") String previous,
                          ObjectProvider<JwtSigningKeys> signingKeysProvider,
                          ObjectProvider<AuthSessionRepository> sessionRepositoryProvider) {
        JwtSigningKeys signingKeys = signingKeysProvider.getIfAvailable(
                () -> new JwtSigningKeys(privateKey, keyId, previous));
        AuthSessionRepository sessionRepository = sessionRepositoryProvider.getIfAvailable();
        if (sessionRepository == null) {
            return token -> { throw new org.springframework.security.oauth2.jwt.JwtException("Auth session repository is not configured"); };
        }
        if ((secretBase64 == null || secretBase64.isBlank()) && !signingKeys.hasRsaSigningKey())
            return token -> { throw new org.springframework.security.oauth2.jwt.JwtException("JWT signing key is not configured"); };
        try {
            NimbusJwtDecoder hs = null;
            if (secretBase64 != null && !secretBase64.isBlank()) {
                byte[] keyBytes = java.util.Base64.getDecoder().decode(secretBase64);
                if (keyBytes.length < 32) throw new IllegalArgumentException("short key");
                hs = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(keyBytes, "HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();
            }
            Map<String, JwtDecoder> rsa = new java.util.HashMap<>();
            for (var entry : signingKeys.publicKeys().entrySet()) rsa.put(entry.getKey(), NimbusJwtDecoder.withPublicKey(entry.getValue()).build());
            OAuth2TokenValidator<Jwt> issuerValidator = JwtValidators.createDefaultWithIssuer("weave-backend");
            OAuth2TokenValidator<Jwt> sessionValidator = jwt -> {
                String sessionId = jwt.getClaimAsString("sid");
                String tokenType = jwt.getClaimAsString("token_type");
                if (sessionId == null || !"access".equals(tokenType)) {
                    return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid access token claims", null));
                }
                try {
                    UUID sid = UUID.fromString(sessionId);
                    UUID userId = UUID.fromString(jwt.getSubject());
                    return sessionRepository.findById(sid)
                            .filter(session -> session.getUserId() != null)
                            .filter(session -> session.getUserId().equals(userId))
                            .filter(session -> session.isActiveAt(OffsetDateTime.now(ZoneOffset.UTC)))
                            .map(session -> OAuth2TokenValidatorResult.success())
                            .orElseGet(() -> OAuth2TokenValidatorResult.failure(
                                    new OAuth2Error("invalid_token", "Session expired or revoked", null)));
                } catch (IllegalArgumentException ex) {
                    return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid session id", null));
                }
            };
            JwtDecoder decoder = new RoutingJwtDecoder(hs, null, rsa);
            // Apply the unchanged issuer/claim/session checks to both algorithm paths.
            return token -> {
                Jwt jwt = decoder.decode(token);
                OAuth2TokenValidatorResult result = new DelegatingOAuth2TokenValidator<>(issuerValidator, sessionValidator).validate(jwt);
                if (result.hasErrors()) throw new org.springframework.security.oauth2.jwt.JwtValidationException("Invalid JWT", result.getErrors());
                return jwt;
            };
        } catch (IllegalArgumentException e) {
            return token -> { throw new org.springframework.security.oauth2.jwt.JwtException("JWT signing key is invalid"); };
        }
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:http://localhost:5173,http://localhost:3000}") String configuredOrigins) {
        List<String> origins = Arrays.stream(configuredOrigins.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).toList();
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-Company-Id"));
        cors.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
