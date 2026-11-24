package com.weave.run.config;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * AI Server → Backend 서비스 인증. Authorization: Bearer는 JWT 리소스 서버 필터가 먼저 가로채므로
 * 별도 헤더(X-Internal-Token)를 쓴다.
 */
public class InternalServiceTokenInterceptor implements HandlerInterceptor {

    public static final String HEADER = "X-Internal-Token";

    private final byte[] expected;

    public InternalServiceTokenInterceptor(String serviceToken) {
        this.expected = serviceToken.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String provided = request.getHeader(HEADER);
        if (expected.length == 0 || provided == null
                || !MessageDigest.isEqual(expected, provided.getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED, "내부 서비스 인증에 실패했습니다.");
        }
        return true;
    }
}
