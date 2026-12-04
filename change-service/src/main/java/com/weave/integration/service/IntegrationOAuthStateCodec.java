package com.weave.integration.service;

import com.weave.global.exception.BusinessException;
import com.weave.integration.entity.IntegrationProvider;
import com.weave.integration.exception.IntegrationErrorCode;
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
 * OAuth state = Base64Url("memberId|provider|만료epoch초|nonce") + "." + Base64Url(HMAC).
 */
@Component
@RequiredArgsConstructor
public class IntegrationOAuthStateCodec {

    static final Duration TTL = Duration.ofMinutes(10);
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final IntegrationTokenCipher tokenCipher;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public String issue(UUID companyMemberId, IntegrationProvider provider) {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        long expires = clock.instant().plus(TTL).getEpochSecond();
        byte[] payload = (companyMemberId + "|" + provider.name() + "|" + expires + "|" + HexFormat.of().formatHex(nonce))
                .getBytes(StandardCharsets.UTF_8);
        return ENC.encodeToString(payload) + "." + ENC.encodeToString(tokenCipher.sign(payload));
    }

    public VerifiedState verify(String state, IntegrationProvider expectedProvider) {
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
            if (parts.length != 4 || Long.parseLong(parts[2]) < clock.instant().getEpochSecond()) {
                throw invalid();
            }
            IntegrationProvider provider = IntegrationProvider.valueOf(parts[1]);
            if (provider != expectedProvider) {
                throw invalid();
            }
            return new VerifiedState(UUID.fromString(parts[0]), provider);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    public record VerifiedState(UUID memberId, IntegrationProvider provider) {
    }

    private static BusinessException invalid() {
        return new BusinessException(IntegrationErrorCode.OAUTH_STATE_INVALID);
    }
}
