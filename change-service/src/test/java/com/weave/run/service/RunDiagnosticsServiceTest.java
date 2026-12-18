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

    @Test void exposesHoldReasonAndA3NeedsStructurally() throws Exception {
        var coordinations = mock(RunCoordinationRepository.class);
        var withCoord = new RunDiagnosticsService(runs, results, coordinations, authorization, mapper);
        var run = AnalysisRun.create(project, request, member, OffsetDateTime.now());
        var now = OffsetDateTime.now();
        run.startAgent(AgentType.AGENT1, now);
        run.applyCommit(AgentType.AGENT1, "a1-res-1", ResultExecutionStatus.COMPLETED, List.of(), RunStatus.RUNNING, now);
        run.startAgent(AgentType.AGENT2, now);
        run.applyCommit(AgentType.AGENT2, "a2-res-1", ResultExecutionStatus.COMPLETED, List.of("a1-res-1"), RunStatus.RUNNING, now);
        run.startAgent(AgentType.AGENT3, now);
        run.applyCommit(AgentType.AGENT3, "a3-res-1", ResultExecutionStatus.COMPLETED, List.of("a1-res-1", "a2-res-1"), RunStatus.RUNNING, now);
        when(runs.findByChangeRequestId(request)).thenReturn(Optional.of(run));
        when(results.findTop20ByRunIdAndExecutionStatusOrderByCreatedAtDesc(run.getRunId(), ResultExecutionStatus.FAILED))
                .thenReturn(List.of());
        var coord = RunCoordination.of(run.getRunId(), "{\"hold_reason\":\"확인 필요 사항에 답하거나 판단을 수정한 뒤 AI 재분석을 눌러 주세요.\"}", "{}", null, now);
        when(coordinations.findByRunId(run.getRunId())).thenReturn(Optional.of(coord));
        var a3Result = RunResult.of(run.getRunId(), AgentType.AGENT3, "a3-res-1", 1, ResultExecutionStatus.COMPLETED, List.of(), """
                {"status":"NEEDS_INPUT","messageText":"PRIVATE",
                 "needs":[
                   {"kind":"more_evidence","item_ids":["item-1"],"topic":"기존 권한 검증 범위 재확인","source":"agent3","target":"agent2","blocking":true},
                   {"kind":"not_required","item_ids":["item-2"],"topic":"참고용 항목","source":"server","target":"none","blocking":false}
                 ]}
                """, now);
        when(results.findByRunIdAndResultId(run.getRunId(), "a3-res-1")).thenReturn(Optional.of(a3Result));

        var diag = withCoord.get(project, request, actor(CompanyRole.ADMIN));
        assertThat(diag.holdReason()).isEqualTo("확인 필요 사항에 답하거나 판단을 수정한 뒤 AI 재분석을 눌러 주세요.");
        assertThat(diag.a3Needs()).hasSize(2);
        assertThat(diag.a3Needs().getFirst().kind()).isEqualTo("more_evidence");
        assertThat(diag.a3Needs().getFirst().topic()).isEqualTo("기존 권한 검증 범위 재확인");
        assertThat(diag.a3Needs().getFirst().source()).isEqualTo("agent3");
        assertThat(diag.a3Needs().getFirst().blocking()).isTrue();
        assertThat(diag.a3Needs().get(1).blocking()).isFalse();
        assertThat(mapper.writeValueAsString(diag)).doesNotContain("PRIVATE");
    }
}
