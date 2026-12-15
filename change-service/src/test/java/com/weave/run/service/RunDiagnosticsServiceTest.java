package com.weave.run.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.run.entity.*;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.repository.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RunDiagnosticsServiceTest {
    final AnalysisRunRepository runs = mock(AnalysisRunRepository.class);
    final RunResultRepository results = mock(RunResultRepository.class);
    final RunAuthorizationGateway authorization = mock(RunAuthorizationGateway.class);
    final ObjectMapper mapper = new ObjectMapper();
    final RunDiagnosticsService service = new RunDiagnosticsService(runs, results, authorization, mapper);
    final UUID project = UUID.randomUUID(), request = UUID.randomUUID(), member = UUID.randomUUID();
    CurrentMember actor(CompanyRole role) { return new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), member, role); }

    @ParameterizedTest
    @EnumSource(value = CompanyRole.class, names = {"PM", "APPROVER", "MEMBER"})
    void deniesNonAdminsBeforeReadingAnyRun(CompanyRole role) {
        assertThatThrownBy(() -> service.get(project, request, actor(role))).isInstanceOf(BusinessException.class);
        verifyNoInteractions(runs, results, authorization);
    }

    @ParameterizedTest
    @EnumSource(value = CompanyRole.class, names = {"OWNER", "ADMIN", "COMPANY_ADMIN"})
    void adminStillNeedsProjectAccess(CompanyRole role) {
        doThrow(new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN))
                .when(authorization).assertCanReadChangeRequest(member, project);
        assertThatThrownBy(() -> service.get(project, request, actor(role))).isInstanceOf(BusinessException.class);
        verifyNoInteractions(runs, results);
    }

    @Test void rejectsCrossProjectRun() {
        when(runs.findByChangeRequestId(request)).thenReturn(Optional.of(
                AnalysisRun.create(UUID.randomUUID(), request, member, OffsetDateTime.now())));
        assertThatThrownBy(() -> service.get(project, request, actor(CompanyRole.ADMIN))).isInstanceOf(BusinessException.class);
        verifyNoInteractions(results);
    }

    @Test void returnsHistoryAndLegacyFallbackWithoutExposingWholePayload() throws Exception {
        var run = AnalysisRun.create(project, request, member, OffsetDateTime.now());
        when(runs.findByChangeRequestId(request)).thenReturn(Optional.of(run));
        var now = OffsetDateTime.now();
        var recent = RunResult.of(run.getRunId(), AgentType.AGENT3, "failure-2", 2, ResultExecutionStatus.FAILED, List.of(), """
                {"customerText":"PRIVATE", "error":{"code":"TOOL_EXECUTION_FAILED","diagnostic":{
                  "schemaVersion":1,"messagePolicy":"STRUCTURAL_ONLY","exceptionType":"ValidationError",
                  "rootCauseType":"ValidationError","message":"Schema validation failed",
                  "provider":"openai","model":"test-model", "rawBody":"PRIVATE",
                  "frames":[{"file":"app/calc.py","function":"calculate","line":42,"locals":"PRIVATE"}]}}}
                """, now);
        var legacy = RunResult.of(run.getRunId(), AgentType.AGENT3, "failure-1", 1,
                ResultExecutionStatus.FAILED, List.of(), "{\"error\":{\"code\":\"TOOL_EXECUTION_FAILED\"}}", now.minusMinutes(1));
        when(results.findTop20ByRunIdAndExecutionStatusOrderByCreatedAtDesc(run.getRunId(), ResultExecutionStatus.FAILED))
                .thenReturn(List.of(recent, legacy));
        var view = service.get(project, request, actor(CompanyRole.ADMIN));
        assertThat(view.failures()).hasSize(2);
        assertThat(view.failures().getFirst().diagnostic().frames().getFirst().line()).isEqualTo(42);
        assertThat(view.failures().get(1).diagnostic()).isNull();
        // Serialize detail separately; the project's mapper supplies JavaTime serialization in production.
        assertThat(mapper.writeValueAsString(view.failures().getFirst().diagnostic())).doesNotContain("PRIVATE", "rawBody", "locals");
    }

    @Test void ignoresUnsafeOldDiagnosticFormat() {
        var run = AnalysisRun.create(project, request, member, OffsetDateTime.now());
        when(runs.findByChangeRequestId(request)).thenReturn(Optional.of(run));
        var result = RunResult.of(run.getRunId(), AgentType.AGENT3, "old", 1, ResultExecutionStatus.FAILED, List.of(),
                "{\"error\":{\"diagnostic\":{\"message\":\"PRIVATE\"}}}", OffsetDateTime.now());
        when(results.findTop20ByRunIdAndExecutionStatusOrderByCreatedAtDesc(run.getRunId(), ResultExecutionStatus.FAILED))
                .thenReturn(List.of(result));
        assertThat(service.get(project, request, actor(CompanyRole.ADMIN)).failures().getFirst().diagnostic()).isNull();
    }
}
