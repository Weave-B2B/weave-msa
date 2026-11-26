package com.weave.identity.jwt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JwtSigningKeysTest {
    @Test
    @DisplayName("실제 공개 지수와 현재·이전 키를 보존한다")
    void preservesExponentAndRotationKeys() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var current = generator.generateKeyPair();
        var previous = generator.generateKeyPair();
        String pem = pem(current.getPrivate().getEncoded());
        String previousValue = Base64.getEncoder().encodeToString(previous.getPublic().getEncoded());

        JwtSigningKeys keys = new JwtSigningKeys(pem, "current", "previous=" + previousValue);

        assertEquals(2, keys.publicKeys().size());
        assertEquals(((RSAPublicKey) current.getPublic()).getPublicExponent(),
                keys.publicKeys().get("current").getPublicExponent());
        assertEquals(previous.getPublic(), keys.publicKeys().get("previous"));
    }

    @Test
    @DisplayName("RSA 설정 오류는 시작 실패로 보고한다")
    void rejectsInvalidRsaConfiguration() throws Exception {
        assertThrows(IllegalStateException.class, () -> new JwtSigningKeys("bad", "kid", ""));
        assertThrows(IllegalStateException.class, () -> new JwtSigningKeys(pem(KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate().getEncoded()), "", ""));
        assertThrows(IllegalStateException.class, () -> new JwtSigningKeys("", "", "previous=bad"));
    }

    private static String pem(byte[] der) {
        return "-----BEGIN " + "PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der)
                + "\n-----END " + "PRIVATE KEY-----";
    }
}
