package com.weave.run.facade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunResult;
import com.weave.run.entity.RunStatus;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunResultRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class OrchestrationDisplayNoTest {
    final AnalysisRunRepository runs = mock(AnalysisRunRepository.class);
    final RunResultRepository results = mock(RunResultRepository.class);
    final OrchestrationFacade facade = new OrchestrationFacade(null, runs, results, new ObjectMapper());

    final UUID changeRequestId = UUID.randomUUID();
    final AnalysisRun run = AnalysisRun.create(UUID.randomUUID(), changeRequestId, UUID.randomUUID(), OffsetDateTime.now());

    private void agent1Result(ResultExecutionStatus status, String payload) {
        ReflectionTestUtils.setField(run.agent(AgentType.AGENT1), "currentResultId", "a1");
        when(runs.findWithAgentsByChangeRequestIds(any())).thenReturn(List.of(run));
        when(results.findByRunIdAndResultId(run.getRunId(), "a1")).thenReturn(Optional.of(
                RunResult.of(run.getRunId(), AgentType.AGENT1, "a1", 1, status, List.of(), payload, OffsetDateTime.now())));
    }

    @Test
    void 저장_순서가_달라도_AI_화면과_같은_번호를_유형_내용으로_짝짓는다() {
        agent1Result(ResultExecutionStatus.COMPLETED, """
                {"items":[
                  {"item_id":"x-1","display_no":"R1","item_type":"function","text":"로그인 추가"},
                  {"item_id":"x-2","display_no":"R2","item_type":"constraint","text":"이번 달까지"},
                  {"item_id":"x-3","display_no":"R3","item_type":"function","text":"로그인 추가"}]}""");
        var deadline = new OrchestrationFacade.ItemRef(UUID.randomUUID(), "이번 달까지", "CONSTRAINT");
        var loginA = new OrchestrationFacade.ItemRef(UUID.randomUUID(), "로그인 추가", "function");
        var loginB = new OrchestrationFacade.ItemRef(UUID.randomUUID(), "로그인 추가", "function");
        var pmAdded = new OrchestrationFacade.ItemRef(UUID.randomUUID(), "PM이 추가한 항목", "function");

        var numbers = facade.displayNos(Map.of(changeRequestId, List.of(deadline, loginA, loginB, pmAdded)));

        assertThat(numbers).containsEntry(deadline.requestItemId(), "R2")
                .containsEntry(loginA.requestItemId(), "R1")
                .containsEntry(loginB.requestItemId(), "R3")
                .doesNotContainKey(pmAdded.requestItemId());
    }

    @Test
    void 실패한_결과나_실행이_없으면_번호를_주지_않는다() {
        agent1Result(ResultExecutionStatus.FAILED, """
                {"items":[{"item_id":"x-1","display_no":"R1","item_type":"function","text":"로그인 추가"}]}""");
        var item = new OrchestrationFacade.ItemRef(UUID.randomUUID(), "로그인 추가", "function");
        assertThat(facade.displayNos(Map.of(changeRequestId, List.of(item)))).isEmpty();

        when(runs.findWithAgentsByChangeRequestIds(any())).thenReturn(List.of());
        assertThat(facade.displayNos(Map.of(changeRequestId, List.of(item)))).isEmpty();
    }

    @Test
    void 진행_상태로_남았지만_보류된_실행은_목록에서_HELD() {
        UUID held = UUID.randomUUID();
        UUID running = UUID.randomUUID();
        when(runs.findStatuses(any())).thenReturn(List.of(view(held, RunStatus.RUNNING), view(running, RunStatus.RUNNING)));
        when(runs.findHeldChangeRequestIds(any())).thenReturn(List.of(held));

        assertThat(facade.listRunStatuses(List.of(held, running)))
                .containsEntry(held, "HELD").containsEntry(running, "RUNNING");
        assertThat(facade.runStatuses(List.of(held, running))).containsEntry(held, "RUNNING");
    }

    private static AnalysisRunRepository.RunStatusView view(UUID id, RunStatus status) {
        return new AnalysisRunRepository.RunStatusView() {
            public UUID getChangeRequestId() { return id; }
            public RunStatus getStatus() { return status; }
        };
    }
}
