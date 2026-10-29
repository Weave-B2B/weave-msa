package com.weave.scope.controller;

import com.weave.scope.dto.CreateJudgmentRequest;
import com.weave.scope.dto.JudgmentResponse;
import com.weave.scope.entity.enums.ScopeStatus;
import com.weave.scope.service.JudgmentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(JudgmentController.class)
class JudgmentControllerTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID REQUEST_ITEM_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final String URL = "/api/v1/projects/{projectId}/request-items/{requestItemId}/judgments";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JudgmentService judgmentService;

    @Test

    @DisplayName("판단을 확정하면 201과 판단을 돌려준다")
    void createReturns201WithJudgment() throws Exception {
        UUID judgmentId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        when(judgmentService.create(eq(PROJECT_ID), eq(REQUEST_ITEM_ID), eq(ACTOR_ID), any(CreateJudgmentRequest.class)))
                .thenReturn(new JudgmentResponse(judgmentId, REQUEST_ITEM_ID, ScopeStatus.OUT_OF_SCOPE, "제외 조항",
                        ACTOR_ID, OffsetDateTime.now(ZoneOffset.UTC), List.of(evidenceId)));

        mockMvc.perform(post(URL, PROJECT_ID, REQUEST_ITEM_ID)
                        .requestAttr("authenticatedCompanyMemberId", ACTOR_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scopeStatus": "OUT_OF_SCOPE", "judgmentReason": "제외 조항", "evidenceIds": ["%s"]}
                                """.formatted(evidenceId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pmJudgmentId").value(judgmentId.toString()))
                .andExpect(jsonPath("$.scopeStatus").value("OUT_OF_SCOPE"))
                .andExpect(jsonPath("$.judgedBy").value(ACTOR_ID.toString()))
                .andExpect(jsonPath("$.evidenceIds[0]").value(evidenceId.toString()));
    }

    @Test

    @DisplayName("행위자가 없으면 401")
    void missingActorReturns401() throws Exception {
        mockMvc.perform(post(URL, PROJECT_ID, REQUEST_ITEM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scopeStatus\": \"IN_SCOPE\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));

        verify(judgmentService, never()).create(any(), any(), any(), any());
    }

    @Test

    @DisplayName("scopeStatus가 없으면 400")
    void missingScopeStatusReturns400() throws Exception {
        assertInvalid("{\"judgmentReason\": \"사유\"}");
    }

    @Test

    @DisplayName("판단 사유가 공백만 있으면 400")
    void blankReasonReturns400() throws Exception {
        assertInvalid("{\"scopeStatus\": \"IN_SCOPE\", \"judgmentReason\": \"   \"}");
    }

    @Test

    @DisplayName("근거 ID에 null이 있으면 400")
    void nullEvidenceIdReturns400() throws Exception {
        assertInvalid("{\"scopeStatus\": \"IN_SCOPE\", \"evidenceIds\": [null]}");
    }

    private void assertInvalid(String body) throws Exception {
        mockMvc.perform(post(URL, PROJECT_ID, REQUEST_ITEM_ID)
                        .requestAttr("authenticatedCompanyMemberId", ACTOR_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));

        verify(judgmentService, never()).create(any(), any(), any(), any());
    }
}
