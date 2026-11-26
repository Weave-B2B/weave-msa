package com.weave.estimate.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.estimate.dto.EstimateDtos.*;
import com.weave.estimate.service.EstimateService;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.CurrentMemberArgumentResolver;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.global.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EstimateControllerTest {

    private final EstimateService service = mock(EstimateService.class);
    private final UUID memberId = UUID.randomUUID();
    private final ObjectMapper mapper = new ObjectMapper();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        @SuppressWarnings("unchecked")
        ObjectProvider<CurrentMemberProvider> providers = mock(ObjectProvider.class);
        CurrentMember member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), memberId, CompanyRole.PM);
        given(providers.getIfAvailable()).willReturn(request -> Optional.of(member));

        mvc = MockMvcBuilders.standaloneSetup(new EstimateController(service))
                .setCustomArgumentResolvers(new CurrentMemberArgumentResolver(providers))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/v1/estimates/reviews/{reviewVersionId}: 산정 요약 정보 조회")
    void getEstimateSummary_200() throws Exception {
        UUID reviewVersionId = UUID.randomUUID();
        EstimateSummaryResponse response = new EstimateSummaryResponse(
                BigDecimal.valueOf(5.5),
                Map.of("BE", BigDecimal.valueOf(3.5), "FE", BigDecimal.valueOf(2.0)),
                BigDecimal.valueOf(2200000),
                BigDecimal.valueOf(3300000),
                BigDecimal.valueOf(0.3333),
                "KRW",
                List.of()
        );

        given(service.getEstimateSummary(reviewVersionId, memberId)).willReturn(response);

        mvc.perform(get("/api/v1/estimates/reviews/" + reviewVersionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMd").value(5.5))
                .andExpect(jsonPath("$.totalPrice").value(3300000))
                .andExpect(jsonPath("$.currency").value("KRW"));

        verify(service).getEstimateSummary(reviewVersionId, memberId);
    }

    @Test
    @DisplayName("PATCH /api/v1/estimates/lines/{estimateLineId}: PM 작업 라인 수정")
    void updateEstimateLine_200() throws Exception {
        UUID estimateLineId = UUID.randomUUID();
        UUID jobRoleId = UUID.randomUUID();
        EstimateLineUpdateRequest request = new EstimateLineUpdateRequest(
                "수정된 작업명", jobRoleId, null, BigDecimal.valueOf(4.0), "가정", "수정 사유"
        );

        EstimateLineResponse response = new EstimateLineResponse(
                estimateLineId, UUID.randomUUID(), jobRoleId, "BE", "수정된 작업명",
                BigDecimal.valueOf(4.0), BigDecimal.valueOf(400000), BigDecimal.valueOf(600000),
                BigDecimal.valueOf(1600000), BigDecimal.valueOf(2400000), "가정", "DRAFT",
                "수정 사유", OffsetDateTime.now(), memberId, null, null
        );

        given(service.updateEstimateLine(eq(estimateLineId), any(), eq(memberId))).willReturn(response);

        mvc.perform(patch("/api/v1/estimates/lines/" + estimateLineId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task").value("수정된 작업명"))
                .andExpect(jsonPath("$.estimatedMd").value(4.0))
                .andExpect(jsonPath("$.estimateEditReason").value("수정 사유"));

        verify(service).updateEstimateLine(eq(estimateLineId), any(), eq(memberId));
    }

    @Test
    @DisplayName("PATCH /api/v1/estimates/lines/{estimateLineId}: 필수값 누락 시 400 Bad Request")
    void updateEstimateLine_validationError_400() throws Exception {
        UUID estimateLineId = UUID.randomUUID();
        // task가 빈 문자열("")이고 공수가 음수(-1.0)인 잘못된 요청
        EstimateLineUpdateRequest invalidRequest = new EstimateLineUpdateRequest(
                "", null, null, BigDecimal.valueOf(-1.0), null, ""
        );

        mvc.perform(patch("/api/v1/estimates/lines/" + estimateLineId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/estimates/proposals/{proposalVersionId}/approval: 내부 결재 상태 조회")
    void getInternalApproval_200() throws Exception {
        UUID proposalVersionId = UUID.randomUUID();
        InternalApprovalResponse response = new InternalApprovalResponse(
                UUID.randomUUID(), proposalVersionId, memberId, memberId, "APPROVED",
                "승인 완료", "hash", OffsetDateTime.now(), OffsetDateTime.now()
        );

        given(service.getInternalApproval(proposalVersionId, memberId)).willReturn(response);

        mvc.perform(get("/api/v1/estimates/proposals/" + proposalVersionId + "/approval"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.internalApprovalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.proposalVersionId").value(proposalVersionId.toString()));

        verify(service).getInternalApproval(proposalVersionId, memberId);
    }
    @Test
    void postApprovalRejectsMalformedHash() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        "/api/v1/estimates/proposals/" + UUID.randomUUID() + "/approval")
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedContentHash\":\"bad\",\"reason\":\"재승인\"}"))
                .andExpect(status().isBadRequest());
        org.mockito.Mockito.verify(service, org.mockito.Mockito.never()).approveProposal(any(), any(), any());
    }

    @Test
    void postApprovalUsesTheAuthenticatedMember() throws Exception {
        UUID proposal = UUID.randomUUID();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        "/api/v1/estimates/proposals/" + proposal + "/approval")
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedContentHash\":\"" + "a".repeat(64) + "\",\"reason\":\"재검토\"}"))
                .andExpect(status().isOk());
        verify(service).approveProposal(eq(proposal), any(), eq(memberId));
    }

}
