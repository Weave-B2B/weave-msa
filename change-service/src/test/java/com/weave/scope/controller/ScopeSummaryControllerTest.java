package com.weave.scope.controller;

import com.weave.global.auth.CompanyRole;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.scope.dto.ScopeSummaryResponse;
import com.weave.scope.service.ScopeSummaryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = ScopeSummaryController.class, excludeAutoConfiguration = {
        SecurityAutoConfiguration.class, OAuth2ResourceServerAutoConfiguration.class})
@ContextConfiguration(classes = ChangeServiceApplication.class)
class ScopeSummaryControllerTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID CHANGE_REQUEST_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final String URL = "/api/v1/projects/{projectId}/change-requests/{changeRequestId}/scope-summary";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ScopeSummaryService scopeSummaryService;

    // 요청자 (G CurrentMember). 401 테스트는 Optional.empty()로 바꾼다
    @MockitoBean
    private CurrentMemberProvider currentMemberProvider;

    @BeforeEach
    void setUpCurrentMember() {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.of(
                new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), ACTOR_ID, CompanyRole.PM)));
    }

    @Test
    @DisplayName("범위 요약을 조회하면 200과 PM 집계를 돌려준다")
    void summarizeReturns200() throws Exception {
        UUID reviewVersionId = UUID.randomUUID();
        when(scopeSummaryService.summarize(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID)).thenReturn(new ScopeSummaryResponse(
                CHANGE_REQUEST_ID, reviewVersionId, 6,
                new ScopeSummaryResponse.PmSummary(3, 0, 3, 0, 3), null));

        mockMvc.perform(get(URL, PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changeRequestId").value(CHANGE_REQUEST_ID.toString()))
                .andExpect(jsonPath("$.reviewVersionId").value(reviewVersionId.toString()))
                .andExpect(jsonPath("$.totalItems").value(6))
                .andExpect(jsonPath("$.pm.judgedItems").value(3))
                .andExpect(jsonPath("$.pm.outOfScope").value(3))
                .andExpect(jsonPath("$.pm.unjudged").value(3))
                .andExpect(jsonPath("$.ai").doesNotExist());
    }

    @Test
    @DisplayName("행위자 없이 범위 요약을 조회하면 401")
    void summarizeWithoutActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(get(URL, PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));

        verify(scopeSummaryService, never()).summarize(any(), any(), any());
    }

    @Test
    @DisplayName("경로의 CR ID가 UUID 형식이 아니면 400")
    void invalidChangeRequestIdPathReturns400() throws Exception {
        mockMvc.perform(get(URL, PROJECT_ID, "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value(startsWith("changeRequestId:")));

        verify(scopeSummaryService, never()).summarize(any(), any(), any());
    }
}
