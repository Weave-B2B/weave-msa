package com.weave.scope.controller;

import com.weave.global.auth.CompanyRole;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.scope.dto.CreateJudgmentRequest;
import com.weave.scope.dto.JudgmentHistoryResponse;
import com.weave.scope.dto.JudgmentResponse;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.entity.enums.EvidenceOrigin;
import com.weave.scope.service.JudgmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = JudgmentController.class, excludeAutoConfiguration = {
        SecurityAutoConfiguration.class, OAuth2ResourceServerAutoConfiguration.class})
@ContextConfiguration(classes = ChangeServiceApplication.class)
class JudgmentControllerTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID REQUEST_ITEM_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final String URL = "/api/v1/projects/{projectId}/request-items/{requestItemId}/judgments";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JudgmentService judgmentService;

    // 요청자 (G CurrentMember). 401 테스트는 Optional.empty()로 바꾼다
    @MockitoBean
    private CurrentMemberProvider currentMemberProvider;

    @BeforeEach
    void setUpCurrentMember() {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.of(
                new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), ACTOR_ID, CompanyRole.PM)));
    }

    @Test
    @DisplayName("판단을 확정하면 201과 판단을 돌려준다")
    void createReturns201WithJudgment() throws Exception {
        UUID judgmentId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        when(judgmentService.create(eq(PROJECT_ID), eq(REQUEST_ITEM_ID), eq(ACTOR_ID), any(CreateJudgmentRequest.class)))
                .thenReturn(new JudgmentResponse(judgmentId, REQUEST_ITEM_ID, ScopeStatus.OUT_OF_SCOPE, "제외 조항",
                        ACTOR_ID, OffsetDateTime.now(ZoneOffset.UTC), List.of(evidenceId)));

        mockMvc.perform(post(URL, PROJECT_ID, REQUEST_ITEM_ID)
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
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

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

    @Test
    @DisplayName("scopeStatus가 enum에 없는 값이면 400")
    void invalidScopeStatusReturns400() throws Exception {
        assertInvalid("{\"scopeStatus\": \"APPROVED_CHANGE\"}")
                .andExpect(jsonPath("$.message").value(startsWith("scopeStatus:")));
    }

    @Test
    @DisplayName("근거 ID가 UUID 형식이 아니면 400")
    void invalidEvidenceIdFormatReturns400() throws Exception {
        assertInvalid("{\"scopeStatus\": \"IN_SCOPE\", \"evidenceIds\": [\"abc\"]}")
                .andExpect(jsonPath("$.message").value(startsWith("evidenceIds[0]:")));
    }

    private ResultActions assertInvalid(String body) throws Exception {
        ResultActions result = mockMvc.perform(post(URL, PROJECT_ID, REQUEST_ITEM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));

        verify(judgmentService, never()).create(any(), any(), any(), any());
        return result;
    }

    @Test
    @DisplayName("경로의 요청 항목 ID가 UUID 형식이 아니면 400")
    void invalidRequestItemIdPathReturns400() throws Exception {
        mockMvc.perform(post(URL, PROJECT_ID, "not-a-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scopeStatus\": \"IN_SCOPE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value(startsWith("requestItemId:")));

        verify(judgmentService, never()).create(any(), any(), any(), any());
    }

    @Test
    @DisplayName("판단 이력을 조회하면 200과 이력을 돌려준다")
    void findHistoryReturns200WithJudgments() throws Exception {
        UUID judgmentId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        when(judgmentService.findHistory(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID)).thenReturn(new JudgmentHistoryResponse(
                REQUEST_ITEM_ID,
                List.of(new JudgmentHistoryResponse.Judgment(judgmentId, 2, ScopeStatus.OUT_OF_SCOPE, "제외 조항",
                        ACTOR_ID, OffsetDateTime.now(ZoneOffset.UTC),
                        List.of(new JudgmentHistoryResponse.Evidence(evidenceId, UUID.randomUUID(), "인용문",
                                EvidenceOrigin.MANUAL, true, OffsetDateTime.now(ZoneOffset.UTC), ACTOR_ID, "기준선과 맞지 않음"))))));

        mockMvc.perform(get(URL, PROJECT_ID, REQUEST_ITEM_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestItemId").value(REQUEST_ITEM_ID.toString()))
                .andExpect(jsonPath("$.judgments[0].pmJudgmentId").value(judgmentId.toString()))
                .andExpect(jsonPath("$.judgments[0].version").value(2))
                .andExpect(jsonPath("$.judgments[0].judgedBy").value(ACTOR_ID.toString()))
                .andExpect(jsonPath("$.judgments[0].evidences[0].itemEvidenceId").value(evidenceId.toString()))
                .andExpect(jsonPath("$.judgments[0].evidences[0].evidenceOrigin").value("MANUAL"))
                .andExpect(jsonPath("$.judgments[0].evidences[0].excluded").value(true))
                .andExpect(jsonPath("$.judgments[0].evidences[0].excludedAt").isNotEmpty())
                .andExpect(jsonPath("$.judgments[0].evidences[0].excludedBy").value(ACTOR_ID.toString()))
                .andExpect(jsonPath("$.judgments[0].evidences[0].exclusionReason").value("기준선과 맞지 않음"));
    }

    @Test
    @DisplayName("행위자 없이 이력을 조회하면 401")
    void findHistoryWithoutActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(get(URL, PROJECT_ID, REQUEST_ITEM_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));

        verify(judgmentService, never()).findHistory(any(), any(), any());
    }
}
