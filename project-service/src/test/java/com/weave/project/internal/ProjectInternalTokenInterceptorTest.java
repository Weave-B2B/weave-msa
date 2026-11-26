package com.weave.project.internal;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.weave.global.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ProjectInternalTokenInterceptorTest {
    @Test
    void rejectsEmptyConfiguredToken() {
        assertThrows(BusinessException.class, () -> invoke(new ProjectInternalTokenInterceptor(""), "anything"));
    }

    @Test
    void rejectsWrongToken() {
        assertThrows(BusinessException.class, () -> invoke(new ProjectInternalTokenInterceptor("secret"), "wrong"));
    }

    @Test
    void acceptsCorrectToken() throws Exception {
        assertTrue(invoke(new ProjectInternalTokenInterceptor("secret"), "secret"));
    }

    private boolean invoke(ProjectInternalTokenInterceptor interceptor, String token) throws Exception {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-Internal-Token")).thenReturn(token);
        return interceptor.preHandle(request, null, new Object());
    }
}
