package com.weave.scope.controller;

import com.weave.global.auth.CompanyRole;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.scope.dto.CreateEvidenceRequest;
import com.weave.scope.dto.EvidenceDetailResponse;
import com.weave.scope.dto.EvidenceExclusionResponse;
import com.weave.scope.dto.EvidenceResponse;
import com.weave.scope.dto.ExcludeEvidenceRequest;
import com.weave.scope.entity.enums.EvidenceOrigin;
import com.weave.scope.service.EvidenceService;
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
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = EvidenceController.class, excludeAutoConfiguration = {
        SecurityAutoConfiguration.class, OAuth2ResourceServerAutoConfiguration.class})
@ContextConfiguration(classes = ChangeServiceApplication.class)
class EvidenceControllerTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID REQUEST_ITEM_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final String URL = "/api/v1/projects/{projectId}/request-items/{requestItemId}/evidences";
    private static final String EXCLUSION_URL = "/api/v1/projects/{projectId}/evidences/{evidenceId}/exclusion";
    private static final String DETAIL_URL = "/api/v1/projects/{projectId}/evidences/{evidenceId}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EvidenceService evidenceService;

    // 요청자 (G CurrentMember). 401 테스트는 Optional.empty()로 바꾼다
    @MockitoBean
    private CurrentMemberProvider currentMemberProvider;

    @BeforeEach
    void setUpCurrentMember() {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.of(
                new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), ACTOR_ID, CompanyRole.PM)));
    }

    @Test
    @DisplayName("근거를 추가하면 201과 근거를 돌려준다")
    void createReturns201WithEvidence() throws Exception {
        UUID evidenceId = UUID.randomUUID();
        UUID chunkId = UUID.randomUUID();
        when(evidenceService.create(eq(PROJECT_ID), eq(REQUEST_ITEM_ID), eq(ACTOR_ID), any(CreateEvidenceRequest.class)))
                .thenReturn(new EvidenceResponse(evidenceId, REQUEST_ITEM_ID, chunkId, "리뷰·별점은 최초 범위 제외",
                        EvidenceOrigin.MANUAL, null, false, ACTOR_ID, OffsetDateTime.now(ZoneOffset.UTC)));

        mockMvc.perform(post(URL, PROJECT_ID, REQUEST_ITEM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentChunkId": "%s", "quote": "리뷰·별점은 최초 범위 제외"}
                                """.formatted(chunkId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.itemEvidenceId").value(evidenceId.toString()))
                .andExpect(jsonPath("$.documentChunkId").value(chunkId.toString()))
                .andExpect(jsonPath("$.evidenceOrigin").value("MANUAL"))
                .andExpect(jsonPath("$.locationVerified").value(false))
                .andExpect(jsonPath("$.createdBy").value(ACTOR_ID.toString()));
    }

    @Test
    @DisplayName("행위자가 없으면 401")
    void missingActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(post(URL, PROJECT_ID, REQUEST_ITEM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"documentChunkId\": \"%s\", \"quote\": \"인용문\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));

        verify(evidenceService, never()).create(any(), any(), any(), any());
    }

    @Test
    @DisplayName("documentChunkId가 없으면 400")
    void missingChunkIdReturns400() throws Exception {
        assertInvalid("{\"quote\": \"인용문\"}");
    }

    @Test
    @DisplayName("인용문이 없으면 400")
    void missingQuoteReturns400() throws Exception {
        assertInvalid("{\"documentChunkId\": \"%s\"}".formatted(UUID.randomUUID()));
    }

    @Test
    @DisplayName("인용문이 공백만 있으면 400")
    void blankQuoteReturns400() throws Exception {
        assertInvalid("{\"documentChunkId\": \"%s\", \"quote\": \"   \"}".formatted(UUID.randomUUID()));
    }

    @Test
    @DisplayName("conflictType이 enum에 없는 값이면 400")
    void invalidConflictTypeReturns400() throws Exception {
        assertInvalid("{\"documentChunkId\": \"%s\", \"quote\": \"인용문\", \"conflictType\": \"WRONG\"}"
                .formatted(UUID.randomUUID()))
                .andExpect(jsonPath("$.message").value(startsWith("conflictType:")));
    }

    @Test
    @DisplayName("documentChunkId가 UUID 형식이 아니면 400")
    void invalidChunkIdFormatReturns400() throws Exception {
        assertInvalid("{\"documentChunkId\": \"abc\", \"quote\": \"인용문\"}")
                .andExpect(jsonPath("$.message").value(startsWith("documentChunkId:")));
    }

    @Test
    @DisplayName("JSON이 깨져 있으면 400")
    void malformedJsonReturns400() throws Exception {
        assertInvalid("{\"documentChunkId\": ");
    }

    private ResultActions assertInvalid(String body) throws Exception {
        ResultActions result = mockMvc.perform(post(URL, PROJECT_ID, REQUEST_ITEM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));

        verify(evidenceService, never()).create(any(), any(), any(), any());
        return result;
    }

    @Test
    @DisplayName("근거를 제외하면 200과 제외 기록을 돌려준다")
    void excludeReturns200WithExclusion() throws Exception {
        UUID evidenceId = UUID.randomUUID();
        when(evidenceService.exclude(eq(PROJECT_ID), eq(evidenceId), eq(ACTOR_ID), any(ExcludeEvidenceRequest.class)))
                .thenReturn(new EvidenceExclusionResponse(evidenceId, REQUEST_ITEM_ID, "현재 기준선과 맞지 않음",
                        ACTOR_ID, OffsetDateTime.now(ZoneOffset.UTC)));

        mockMvc.perform(patch(EXCLUSION_URL, PROJECT_ID, evidenceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exclusionReason\": \"현재 기준선과 맞지 않음\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemEvidenceId").value(evidenceId.toString()))
                .andExpect(jsonPath("$.requestItemId").value(REQUEST_ITEM_ID.toString()))
                .andExpect(jsonPath("$.exclusionReason").value("현재 기준선과 맞지 않음"))
                .andExpect(jsonPath("$.excludedBy").value(ACTOR_ID.toString()))
                .andExpect(jsonPath("$.excludedAt").isNotEmpty());
    }

    @Test
    @DisplayName("행위자 없이 근거를 제외하면 401")
    void excludeWithoutActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(patch(EXCLUSION_URL, PROJECT_ID, UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exclusionReason\": \"사유\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));

        verify(evidenceService, never()).exclude(any(), any(), any(), any());
    }

    @Test
    @DisplayName("제외 사유가 없으면 400")
    void excludeWithoutReasonReturns400() throws Exception {
        assertInvalidExclusion("{}");
    }

    @Test
    @DisplayName("제외 사유가 공백만 있으면 400")
    void excludeWithBlankReasonReturns400() throws Exception {
        assertInvalidExclusion("{\"exclusionReason\": \"   \"}");
    }

    private void assertInvalidExclusion(String body) throws Exception {
        mockMvc.perform(patch(EXCLUSION_URL, PROJECT_ID, UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));

        verify(evidenceService, never()).exclude(any(), any(), any(), any());
    }

    @Test
    @DisplayName("근거 상세를 조회하면 200과 근거를 돌려준다 (인용 위치는 A 연동 전이라 null)")
    void findDetailReturns200() throws Exception {
        UUID evidenceId = UUID.randomUUID();
        when(evidenceService.findDetail(PROJECT_ID, evidenceId, ACTOR_ID)).thenReturn(new EvidenceDetailResponse(
                evidenceId, REQUEST_ITEM_ID, "인용문", EvidenceOrigin.MANUAL, null, null, false,
                ACTOR_ID, OffsetDateTime.now(ZoneOffset.UTC), false, null, null, null, null));

        mockMvc.perform(get(DETAIL_URL, PROJECT_ID, evidenceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemEvidenceId").value(evidenceId.toString()))
                .andExpect(jsonPath("$.evidenceOrigin").value("MANUAL"))
                .andExpect(jsonPath("$.excluded").value(false))
                .andExpect(jsonPath("$.source").doesNotExist());
    }

    @Test
    @DisplayName("행위자 없이 근거 상세를 조회하면 401")
    void findDetailWithoutActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(get(DETAIL_URL, PROJECT_ID, UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));

        verify(evidenceService, never()).findDetail(any(), any(), any());
    }

    @Test
    @DisplayName("경로의 근거 ID가 UUID 형식이 아니면 400")
    void invalidEvidenceIdPathReturns400() throws Exception {
        mockMvc.perform(get(DETAIL_URL, PROJECT_ID, "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value(startsWith("evidenceId:")));

        verify(evidenceService, never()).findDetail(any(), any(), any());
    }
}
