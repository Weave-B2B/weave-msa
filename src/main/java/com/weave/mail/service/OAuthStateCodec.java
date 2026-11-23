package com.weave.mail.service;

import com.weave.global.exception.BusinessException;
import com.weave.mail.exception.MailErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * OAuth state = Base64Url("memberId|만료epoch초|nonce") + "." + Base64Url(HMAC).
 * 콜백은 로그인 토큰 없이 들어오므로, 누가 연결을 시작했는지를 서명된 state로 확인한다 (CSRF 방지 포함).
 */
@Component
@RequiredArgsConstructor
public class OAuthStateCodec {

    static final Duration TTL = Duration.ofMinutes(10);
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final TokenCipher tokenCipher;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public String issue(UUID companyMemberId) {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        long expires = clock.instant().plus(TTL).getEpochSecond();
        byte[] payload = (companyMemberId + "|" + expires + "|" + HexFormat.of().formatHex(nonce))
                .getBytes(StandardCharsets.UTF_8);
        return ENC.encodeToString(payload) + "." + ENC.encodeToString(tokenCipher.sign(payload));
    }

    /** 서명·만료를 확인하고 연결을 시작한 구성원 ID를 돌려준다 */
    public UUID verify(String state) {
        try {
            int dot = state == null ? -1 : state.indexOf('.');
            if (dot <= 0) {
                throw invalid();
            }
            byte[] payload = DEC.decode(state.substring(0, dot));
            byte[] signature = DEC.decode(state.substring(dot + 1));
            if (!MessageDigest.isEqual(tokenCipher.sign(payload), signature)) {
                throw invalid();
            }
            String[] parts = new String(payload, StandardCharsets.UTF_8).split("\\|");
            if (parts.length != 3 || Long.parseLong(parts[1]) < clock.instant().getEpochSecond()) {
                throw invalid();
            }
            return UUID.fromString(parts[0]);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(MailErrorCode.OAUTH_STATE_INVALID);
    }
}
