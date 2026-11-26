package com.weave.common.security;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Google ID Token의 서명, issuer, audience, 만료 시간을 Google 공식 라이브러리로 검증한다. */
@Component
public class GoogleIdTokenVerifierService {

    private final String clientId;
    private volatile GoogleIdTokenVerifier verifier;

    public GoogleIdTokenVerifierService(
            @Value("${app.security.google.client-id:}") String clientId) {
        this.clientId = clientId;
    }

    public VerifiedGoogleIdentity verify(String rawIdToken) {
        if (!StringUtils.hasText(clientId)) {
            throw new BusinessException(CommonErrorCode.GOOGLE_CLIENT_ID_NOT_CONFIGURED);
        }
        if (!StringUtils.hasText(rawIdToken)) {
            throw new BusinessException(CommonErrorCode.GOOGLE_ID_TOKEN_INVALID);
        }

        try {
            GoogleIdToken idToken = getVerifier().verify(rawIdToken);
            if (idToken == null) {
                throw new BusinessException(CommonErrorCode.GOOGLE_ID_TOKEN_INVALID);
            }

            GoogleIdToken.Payload payload = idToken.getPayload();
            String subject = payload.getSubject();
            String email = payload.getEmail();
            boolean emailVerified = Boolean.TRUE.equals(payload.getEmailVerified());
            Object rawName = payload.get("name");
            String name = rawName instanceof String value ? value : null;

            if (!StringUtils.hasText(subject) || !StringUtils.hasText(email)) {
                throw new BusinessException(CommonErrorCode.GOOGLE_ID_TOKEN_INVALID);
            }
            if (!emailVerified) {
                throw new BusinessException(CommonErrorCode.GOOGLE_EMAIL_NOT_VERIFIED);
            }
            return new VerifiedGoogleIdentity(subject, email.trim().toLowerCase(), name);
        } catch (IOException e) {
            // Google 공개키 조회/갱신 실패 등 공급자 일시 장애. 토큰 원문은 로그로 남기지 않는다.
            throw new BusinessException(CommonErrorCode.GOOGLE_IDENTITY_PROVIDER_UNAVAILABLE);
        } catch (GeneralSecurityException e) {
            throw new BusinessException(CommonErrorCode.GOOGLE_ID_TOKEN_INVALID);
        }
    }

    private GoogleIdTokenVerifier getVerifier() {
        GoogleIdTokenVerifier current = verifier;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (verifier == null) {
                verifier = new GoogleIdTokenVerifier.Builder(
                        new NetHttpTransport(), GsonFactory.getDefaultInstance())
                        .setAudience(Collections.singletonList(clientId))
                        .build();
            }
            return verifier;
        }
    }
}
