package com.weave.mail.client;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.weave.mail.config.GmailProperties;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Pub/Sub push 요청의 OIDC 토큰 검증: Google 서명·만료·audience + 구독에 설정한 서비스 계정 이메일.
 * audience·서비스 계정이 설정되지 않았으면 모든 요청을 거절한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PubSubTokenVerifier {

    private final GmailProperties properties;
    private volatile GoogleIdTokenVerifier verifier;

    public boolean verify(String authorizationHeader) {
        if (!StringUtils.hasText(properties.pushAudience()) || !StringUtils.hasText(properties.pushServiceAccount())) {
            return false;
        }
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            return false;
        }
        try {
            GoogleIdToken token = verifier().verify(authorizationHeader.substring("Bearer ".length()).trim());
            if (token == null) {
                return false;
            }
            GoogleIdToken.Payload payload = token.getPayload();
            return Boolean.TRUE.equals(payload.getEmailVerified())
                    && properties.pushServiceAccount().equalsIgnoreCase(payload.getEmail());
        } catch (Exception e) {
            log.warn("[Gmail] push 토큰 검증 실패: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private GoogleIdTokenVerifier verifier() {
        GoogleIdTokenVerifier current = verifier;
        if (current == null) {
            synchronized (this) {
                if (verifier == null) {
                    verifier = new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                            .setAudience(List.of(properties.pushAudience()))
                            .build();
                }
                current = verifier;
            }
        }
        return current;
    }
}
