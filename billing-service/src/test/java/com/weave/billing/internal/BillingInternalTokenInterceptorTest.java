package com.weave.billing.internal;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.global.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BillingInternalTokenInterceptorTest {
    @Test
    @DisplayName("서버 토큰이 비어 있으면 거부한다")
    void rejectsEmptyConfiguredToken() {
        assertThrows(BusinessException.class, () -> invoke(new BillingInternalTokenInterceptor(""), "anything"));
    }

    @Test
    @DisplayName("잘못된 토큰을 거부한다")
    void rejectsWrongToken() {
        assertThrows(BusinessException.class, () -> invoke(new BillingInternalTokenInterceptor("secret"), "wrong"));
    }

    @Test
    @DisplayName("올바른 토큰을 허용한다")
    void acceptsCorrectToken() throws Exception {
        assertTrue(invoke(new BillingInternalTokenInterceptor("secret"), "secret"));
    }

    private boolean invoke(BillingInternalTokenInterceptor interceptor, String token) throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("X-Internal-Token")).thenReturn(token);
        return interceptor.preHandle(request, null, new Object());
    }
}
