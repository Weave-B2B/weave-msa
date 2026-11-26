package com.weave.global.config;

import com.nimbusds.jwt.SignedJWT;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.BadJwtException;
/** JWT 헤더의 알고리즘에 따라 HS256 또는 JWKS decoder로 전달한다. */
final class RoutingJwtDecoder implements JwtDecoder {
    private final JwtDecoder hs;
    private final JwtDecoder rs;

    RoutingJwtDecoder(JwtDecoder hs, JwtDecoder rs) {
        this.hs = hs;
        this.rs = rs;
    }

    @Override
    public Jwt decode(String token) {
        try {
            var header = SignedJWT.parse(token).getHeader();
            if ("HS256".equals(header.getAlgorithm().getName())) {
                if (hs == null) throw bad("HS256 is not configured");
                return hs.decode(token);
            }
            if (!"RS256".equals(header.getAlgorithm().getName())
                    || header.getKeyID() == null || rs == null) {
                throw bad("Unsupported JWT algorithm or missing kid");
            }
            return rs.decode(token);
        } catch (BadJwtException e) {
            throw e;
        } catch (Exception e) {
            throw new BadJwtException("Invalid JWT header", e);
        }
    }

    private static BadJwtException bad(String message) {
        return new BadJwtException(message);
    }
}
