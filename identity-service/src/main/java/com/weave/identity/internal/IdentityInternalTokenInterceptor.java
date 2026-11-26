package com.weave.identity.internal;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.web.servlet.HandlerInterceptor;

/** X-Internal-Token으로 identity 내부 API 호출자를 상수 시간 비교로 인증한다. */
public class IdentityInternalTokenInterceptor implements HandlerInterceptor {
    private final byte[] expected;
    public IdentityInternalTokenInterceptor(String token) { this.expected = token.getBytes(StandardCharsets.UTF_8); }
    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String provided = request.getHeader("X-Internal-Token");
        if (expected.length == 0 || provided == null || !MessageDigest.isEqual(expected, provided.getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED, "내부 서비스 인증에 실패했습니다.");
        return true;
    }
}
