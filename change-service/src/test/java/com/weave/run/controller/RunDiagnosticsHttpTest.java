package com.weave.run.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.auth.*;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.repository.*;
import com.weave.run.service.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class RunDiagnosticsHttpTest {
    @Test void realRouteDeniesMemberAndDoesNotCacheAdminResponse() throws Exception {
        var runs = mock(AnalysisRunRepository.class);
        var results = mock(RunResultRepository.class);
        var authorization = mock(RunAuthorizationGateway.class);
        var service = new RunDiagnosticsService(runs, results, authorization, new ObjectMapper());
        var controller = new OrchestrationController(mock(OrchestrationBridgeService.class), service);
        var project = UUID.randomUUID(); var request = UUID.randomUUID();
        for (var role : new CompanyRole[]{CompanyRole.MEMBER, CompanyRole.ADMIN}) {
            var actor = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), role);
            // Substitute only authentication; routing, service authorization and JSON responses are real.
            var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler())
                    .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                        public boolean supportsParameter(MethodParameter p) { return p.getParameterType() == CurrentMember.class; }
                        public Object resolveArgument(MethodParameter p, ModelAndViewContainer c, NativeWebRequest r,
                                org.springframework.web.bind.support.WebDataBinderFactory f) { return actor; }
                    }).build();
            var response = mvc.perform(get("/api/v1/projects/{p}/change-requests/{r}/orchestrations/diagnostics", project, request));
            if (role == CompanyRole.MEMBER) {
                response.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_FORBIDDEN"));
                verifyNoInteractions(runs, results);
            } else {
                response.andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.failures").isEmpty());
            }
        }
    }
}
