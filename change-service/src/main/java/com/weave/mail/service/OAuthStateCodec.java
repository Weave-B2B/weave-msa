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
 * OAuth state = Base64Url("memberId|만료epoch초|nonce[|composeConnectionId]") + "." + Base64Url(HMAC).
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
        return issue(companyMemberId, null);
    }

    public String issueCompose(UUID companyMemberId, UUID connectionId) {
        return issue(companyMemberId, java.util.Objects.requireNonNull(connectionId));
    }

    private String issue(UUID companyMemberId, UUID composeConnectionId) {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        long expires = clock.instant().plus(TTL).getEpochSecond();
        String suffix = composeConnectionId == null ? "" : "|" + composeConnectionId;
        byte[] payload = (companyMemberId + "|" + expires + "|" + HexFormat.of().formatHex(nonce) + suffix)
                .getBytes(StandardCharsets.UTF_8);
        return ENC.encodeToString(payload) + "." + ENC.encodeToString(tokenCipher.sign(payload));
    }

    /** 서명·만료를 확인하고 연결을 시작한 구성원 ID를 돌려준다 */
    public UUID verify(String state) {
        return verifyRequest(state).memberId();
    }

    public VerifiedState verifyRequest(String state) {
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
            if ((parts.length != 3 && parts.length != 4)
                    || Long.parseLong(parts[1]) < clock.instant().getEpochSecond()) {
                throw invalid();
            }
            return new VerifiedState(UUID.fromString(parts[0]),
                    parts.length == 4 ? UUID.fromString(parts[3]) : null);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    public record VerifiedState(UUID memberId, UUID composeConnectionId) {
        public boolean composeUpgrade() {
            return composeConnectionId != null;
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(MailErrorCode.OAUTH_STATE_INVALID);
    }
}
