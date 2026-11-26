package com.weave.identity.internal.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.MemberLookup;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.identity.internal.IdentityInternalTokenInterceptor;
import com.weave.identity.internal.service.MemberLookupService;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalMemberLookupControllerTest {
    private final MemberLookupService service = mock(MemberLookupService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new InternalMemberLookupController(service))
            .addInterceptors(new IdentityInternalTokenInterceptor("secret"))
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    private final UUID user = UUID.randomUUID(), session = UUID.randomUUID(), company = UUID.randomUUID(), member = UUID.randomUUID();

    @Test
    @DisplayName("토큰이 없거나 틀리면 401을 반환한다")
    void rejectsMissingOrWrongToken() throws Exception {
        mvc.perform(get("/internal/v1/auth/members").param("userId", user.toString()).param("sessionId", session.toString()).param("companyId", company.toString()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
        mvc.perform(get("/internal/v1/auth/members").header("X-Internal-Token", "wrong").param("userId", user.toString()).param("sessionId", session.toString()).param("companyId", company.toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("맞는 토큰이면 응답 필드를 반환한다")
    void returnsLookupResponseWithValidToken() throws Exception {
        when(service.find(user, session, company)).thenReturn(new MemberLookup.MemberLookupResult(member, CompanyRole.ADMIN));
        mvc.perform(get("/internal/v1/auth/members").header("X-Internal-Token", "secret")
                        .param("userId", user.toString()).param("sessionId", session.toString()).param("companyId", company.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE_MEMBER"))
                .andExpect(jsonPath("$.companyMemberId").value(member.toString())).andExpect(jsonPath("$.companyRole").value("ADMIN"));
    }

    @Test
    @DisplayName("누락·잘못된 UUID 파라미터는 400을 반환한다")
    void rejectsInvalidParameters() throws Exception {
        mvc.perform(get("/internal/v1/auth/members").header("X-Internal-Token", "secret")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
        mvc.perform(get("/internal/v1/auth/members").header("X-Internal-Token", "secret")
                        .param("userId", "bad").param("sessionId", session.toString()).param("companyId", company.toString()))
                .andExpect(status().isBadRequest());
    }
}
