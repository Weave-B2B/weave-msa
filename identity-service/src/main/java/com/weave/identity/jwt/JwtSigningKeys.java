package com.weave.identity.jwt;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** JWT RSA 키를 시작 시 파싱하고 현재·이전 공개키를 보관하는 설정 빈이다. */
@Component
public class JwtSigningKeys {
    private final PrivateKey privateKey;
    private final String keyId;
    private final Map<String, RSAPublicKey> publicKeys;

    public JwtSigningKeys(@Value("${app.security.jwt.rsa.private-key:}") String privatePem,
                          @Value("${app.security.jwt.rsa.key-id:}") String keyId,
                          @Value("${app.security.jwt.rsa.previous-public-keys:}") String previous) {
        this.keyId = keyId;
        this.privateKey = parsePrivate(privatePem, keyId);
        this.publicKeys = parsePublicKeys(privateKey, keyId, previous);
    }

    public boolean hasRsaSigningKey() { return privateKey != null; }
    public PrivateKey privateKey() { return privateKey; }
    public String keyId() { return keyId; }
    public Map<String, RSAPublicKey> publicKeys() { return publicKeys; }

    private static PrivateKey parsePrivate(String pem, String keyId) {
        if (!StringUtils.hasText(pem)) return null;
        if (!StringUtils.hasText(keyId)) throw new IllegalStateException("RSA key-id is required");
        try {
            String value = pem.replace("\\n", "\n")
                    .replaceAll("-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\\s", "");
            return KeyFactory.getInstance("RSA").generatePrivate(
                    new PKCS8EncodedKeySpec(Base64.getDecoder().decode(value)));
        } catch (Exception e) {
            throw new IllegalStateException("RSA private key configuration is invalid", e);
        }
    }

    private static Map<String, RSAPublicKey> parsePublicKeys(PrivateKey privateKey, String keyId, String previous) {
        Map<String, RSAPublicKey> keys = new LinkedHashMap<>();
        try {
            if (privateKey != null) {
                if (!(privateKey instanceof RSAPrivateCrtKey crt)) {
                    throw new IllegalStateException("RSA private key must contain CRT public exponent");
                }
                PublicKey publicKey = KeyFactory.getInstance("RSA").generatePublic(
                        new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
                keys.put(keyId, (RSAPublicKey) publicKey);
            }
            if (StringUtils.hasText(previous)) {
                for (String entry : previous.split("\\s*,\\s*")) {
                    int separator = entry.indexOf('=');
                    if (separator <= 0) throw new IllegalArgumentException("previous RSA key must be kid=Base64-DER");
                    String kid = entry.substring(0, separator).trim();
                    byte[] der = Base64.getDecoder().decode(entry.substring(separator + 1).trim());
                    PublicKey publicKey = KeyFactory.getInstance("RSA")
                            .generatePublic(new X509EncodedKeySpec(der));
                    keys.put(kid, (RSAPublicKey) publicKey);
                }
            }
            return Map.copyOf(keys);
        } catch (Exception e) {
            throw new IllegalStateException("RSA public key configuration is invalid", e);
        }
    }

    /** RSA 공개키 정수값을 JWKS용 Base64URL로 변환한다. */
    public static String base64Url(BigInteger value) {
        byte[] bytes = value.toByteArray();
        if (bytes.length > 1 && bytes[0] == 0) bytes = java.util.Arrays.copyOfRange(bytes, 1, bytes.length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
