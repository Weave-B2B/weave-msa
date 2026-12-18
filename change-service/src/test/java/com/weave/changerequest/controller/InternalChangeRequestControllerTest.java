package com.weave.changerequest.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.weave.changerequest.dto.ChangeRequestCount;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changerequest.service.ReanalysisMarker;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.run.config.InternalServiceTokenInterceptor;
import com.weave.run.facade.OrchestrationFacade;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.weave.changerequest.dto.RequestItemContext;

class InternalChangeRequestControllerTest {
    private static final String TOKEN = UUID.randomUUID().toString();
    private final ChangeRequestFacade facade = mock(ChangeRequestFacade.class);
    private final ReanalysisMarker marker = mock(ReanalysisMarker.class);
    private final OrchestrationFacade orchestrationFacade = mock(OrchestrationFacade.class);
    private MockMvc mvc;
    private final UUID project = UUID.randomUUID();
    private final UUID baseline = UUID.randomUUID();

    @Test
    @DisplayName("정산용 요청 항목 컨텍스트 API는 토큰과 필드 이름을 검증한다")
    void requestItemContextReturnsFieldsWithToken() throws Exception {
        UUID item = UUID.randomUUID(), request = UUID.randomUUID(), review = UUID.randomUUID();
        when(facade.getRequestItemContext(item)).thenReturn(new RequestItemContext(item, request, project, review, null, null));
        mvc.perform(get("/internal/v1/change-requests/request-items/{id}/context", item).header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestItemId").value(item.toString()))
                .andExpect(jsonPath("$.changeRequestId").value(request.toString())).andExpect(jsonPath("$.projectId").value(project.toString()))
                .andExpect(jsonPath("$.reviewVersionId").value(review.toString()));
    }

    @Test
    @DisplayName("정산용 요청 항목 컨텍스트 API는 토큰이 없으면 401이다")
    void requestItemContextWithoutTokenReturns401() throws Exception {
        mvc.perform(get("/internal/v1/change-requests/request-items/{id}/context", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new InternalChangeRequestController(facade, marker, orchestrationFacade))
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("변경 요청과 재분석 대상 개수를 반환한다")
    void countsAndReanalysisCountReturnExpectedFields() throws Exception {
        when(facade.countChangeRequests(java.util.List.of(project))).thenReturn(Map.of(project, new ChangeRequestCount(2, 5, 1)));
        when(facade.countReanalysisTargets(baseline)).thenReturn(3L);
        mvc.perform(post("/internal/v1/change-requests/counts").header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"projectIds\":[\"" + project + "\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$['" + project + "'].openCount").value(2)).andExpect(jsonPath("$['" + project + "'].totalCount").value(5))
                .andExpect(jsonPath("$['" + project + "'].openChangeCount").value(1));
        mvc.perform(get("/internal/v1/change-requests/reanalysis-targets/count").header("X-Internal-Token", TOKEN).param("baselineId", baseline.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(3));
    }

    @Test
    @DisplayName("빈 목록은 빈 객체이고 필수 필드 누락은 400이다")
    void emptyIdsReturnEmptyAndMissingFieldsReturn400() throws Exception {
        when(facade.countChangeRequests(java.util.List.of())).thenReturn(Map.of());
        mvc.perform(post("/internal/v1/change-requests/counts").header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content("{\"projectIds\":[]}"))
                .andExpect(status().isOk()).andExpect(content().json("{}"));
        mvc.perform(post("/internal/v1/change-requests/counts").header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/internal/v1/change-requests/reanalysis-targets/count").header("X-Internal-Token", TOKEN))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("토큰 누락과 오류는 POST·GET 모두 401이다")
    void missingOrWrongTokenReturns401ForPostAndGet() throws Exception {
        mvc.perform(post("/internal/v1/change-requests/counts").contentType(MediaType.APPLICATION_JSON).content("{\"projectIds\":[]}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/v1/change-requests/reanalysis-targets/count").header("X-Internal-Token", UUID.randomUUID().toString()).param("baselineId", baseline.toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("기준선 변경을 처리하고 표시 개수를 반환한다")
    void baselineChangedReturnsMarkedCount() throws Exception {
        when(marker.markForBaselineChange(project, baseline)).thenReturn(4L);
        mvc = MockMvcBuilders.standaloneSetup(new InternalChangeRequestController(facade, marker, orchestrationFacade))
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(post("/internal/v1/change-requests/baseline-changed")
                        .header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"" + project + "\",\"previousBaselineId\":\"" + baseline
                                + "\",\"newBaselineId\":\"" + UUID.randomUUID()
                                + "\",\"newBaselineVersionNo\":2,\"changedBy\":\"" + UUID.randomUUID()
                                + "\",\"changedAt\":\"2026-11-26T10:00:00Z\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.markedCount").value(4));
        verify(marker).markForBaselineChange(project, baseline);
    }

    @Test
    @DisplayName("기준선 변경 projectId 누락은 400이다")
    void baselineChangedWithoutProjectIdReturns400() throws Exception {
        mvc = MockMvcBuilders.standaloneSetup(new InternalChangeRequestController(facade, marker, orchestrationFacade))
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(post("/internal/v1/change-requests/baseline-changed")
                        .header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newBaselineId\":\"" + UUID.randomUUID()
                                + "\",\"newBaselineVersionNo\":2,\"changedBy\":\"" + UUID.randomUUID()
                                + "\",\"changedAt\":\"2026-11-26T10:00:00Z\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("기준선 변경 토큰 누락과 오류는 401이다")
    void baselineChangedWithoutOrWithWrongTokenReturns401() throws Exception {
        mvc = MockMvcBuilders.standaloneSetup(new InternalChangeRequestController(facade, marker, orchestrationFacade))
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        String body = "{\"projectId\":\"" + project + "\",\"newBaselineId\":\"" + UUID.randomUUID()
                + "\",\"newBaselineVersionNo\":2,\"changedBy\":\"" + UUID.randomUUID()
                + "\",\"changedAt\":\"2026-11-26T10:00:00Z\"}";
        mvc.perform(post("/internal/v1/change-requests/baseline-changed").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/v1/change-requests/baseline-changed").header("X-Internal-Token", "wrong")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }
}
