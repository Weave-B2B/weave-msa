package com.weave.identity.jwt;

import com.nimbusds.jwt.SignedJWT;
import java.util.Map;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.BadJwtException;

/** JWT 헤더의 알고리즘과 kid에 따라 identity 검증 decoder를 선택한다. */
public final class RoutingJwtDecoder implements JwtDecoder {
    private final JwtDecoder hs;
    private final JwtDecoder rs;
    private final Map<String, JwtDecoder> rsaByKid;
    public RoutingJwtDecoder(JwtDecoder hs, JwtDecoder rs, Map<String, JwtDecoder> rsaByKid) { this.hs = hs; this.rs = rs; this.rsaByKid = rsaByKid; }
    public Jwt decode(String token) {
        try {
            var header = SignedJWT.parse(token).getHeader();
            if ("HS256".equals(header.getAlgorithm().getName())) {
                if (hs == null) throw new BadJwtException("HS256 is not configured");
                return hs.decode(token);
            }
            if (!"RS256".equals(header.getAlgorithm().getName()) || header.getKeyID() == null)
                throw new BadJwtException("Only RS256 with kid or configured HS256 is accepted");
            JwtDecoder decoder = rsaByKid.get(header.getKeyID());
            if (decoder == null) throw new BadJwtException("Unknown RSA key id");
            return decoder.decode(token);
        } catch (BadJwtException e) { throw e; } catch (Exception e) { throw new BadJwtException("Invalid JWT header", e); }
    }
}
