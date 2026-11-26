package com.weave.identity.jwt;

import java.security.interfaces.RSAPublicKey;
import java.util.List;
import java.util.Map;
import com.weave.identity.jwt.JwtSigningKeys;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JwksController {
    private final JwtSigningKeys signingKeys;
    public JwksController(JwtSigningKeys signingKeys) { this.signingKeys = signingKeys; }
    @GetMapping("/.well-known/jwks.json")
    public Map<String, Object> jwks() {
        List<Map<String, String>> result = signingKeys.publicKeys().entrySet().stream().map(e -> {
            RSAPublicKey key = e.getValue();
            return Map.of("kty", "RSA", "kid", e.getKey(), "use", "sig", "alg", "RS256",
                    "n", JwtSigningKeys.base64Url(key.getModulus()), "e", JwtSigningKeys.base64Url(key.getPublicExponent()));
        }).toList();
        return Map.of("keys", result);
    }
}
