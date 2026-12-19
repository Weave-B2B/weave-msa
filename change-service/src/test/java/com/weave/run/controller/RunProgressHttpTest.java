package com.weave.run.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.run.config.InternalServiceTokenInterceptor;
import com.weave.run.dto.RunProgressDtos.ProgressEventView;
import com.weave.run.dto.RunProgressDtos.RunProgressResponse;
import com.weave.run.service.OrchestrationBridgeService;
import com.weave.run.service.RunDiagnosticsService;
import com.weave.run.service.RunProgressService;
import com.weave.run.service.RunStateService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

class RunProgressHttpTest {

    @Test
    @DisplayName("내부 progress 적재 API는 서비스 토큰 검증 후 이벤트를 저장한다")
    void internalAppendProgressRequiresTokenAndDelegates() throws Exception {
        UUID runId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        RunStateService stateService = mock(RunStateService.class);
        RunProgressService progressService = mock(RunProgressService.class);
        when(progressService.appendProgress(eq(runId), any())).thenReturn(1);

        InternalRunController controller = new InternalRunController(stateService);
        controller.setProgressService(progressService);

        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new RunExceptionHandler(), new GlobalExceptionHandler())
                .addInterceptors(new InternalServiceTokenInterceptor("tok"))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()))
                .build();

        String body = """
                {
                  "events": [
                    {
                      "event_id": "evt-1",
                      "stage_id": "assess_scope",
                      "agent_id": "agent2",
                      "event_type": "tool_start",
                      "icon_type": "search",
                      "tool_name": "search_docs",
                      "status": "running",
                      "message": "계약 문서에서 '관리자 승인'을 검색하고 있어요."
                    }
                  ]
                }
                """;

        mvc.perform(post("/internal/v1/runs/{runId}/progress", runId)
                        .header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/internal/v1/runs/{runId}/progress", runId)
                        .header("X-Internal-Token", "tok")
                        .header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1));

        verify(progressService).appendProgress(eq(runId), any());
    }

    @Test
    @DisplayName("공개 progress 조회 API는 afterSeq 이후 이벤트를 반환하고 캐시하지 않는다")
    void publicGetProgressReturnsDeltaAndNoStore() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        CurrentMember actor = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);

        OrchestrationBridgeService bridge = mock(OrchestrationBridgeService.class);
        RunDiagnosticsService diagnostics = mock(RunDiagnosticsService.class);
        ProgressEventView event = new ProgressEventView(
                12L, "evt-12", runId, "estimate_impact", "agent3", "exec-3", 1,
                "call-1", "tool_start", "jira", "search_jira_issues", "running",
                "Jira에서 '로그인' 관련 작업을 검색하고 있어요.",
                Map.of("query", "로그인"), null, null, "2026-12-19T02:20:00Z"
        );
        when(bridge.getProgress(projectId, requestId, actor.companyMemberId(), 10L))
                .thenReturn(new RunProgressResponse(runId, 12L, List.of(event)));

        OrchestrationController controller = new OrchestrationController(bridge, diagnostics);
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override public boolean supportsParameter(MethodParameter p) { return p.getParameterType() == CurrentMember.class; }
                    @Override public Object resolveArgument(MethodParameter p, ModelAndViewContainer c, NativeWebRequest r,
                                                          org.springframework.web.bind.support.WebDataBinderFactory f) { return actor; }
                })
                .build();

        mvc.perform(get("/api/v1/projects/{p}/change-requests/{r}/orchestrations/progress", projectId, requestId)
                        .param("afterSeq", "10"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.lastSeq").value(12))
                .andExpect(jsonPath("$.events[0].iconType").value("jira"))
                .andExpect(jsonPath("$.events[0].argsSummary.query").value("로그인"));
    }
}
