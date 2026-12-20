package com.weave.run.facade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.weave.run.entity.AgentStatus;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.repository.AnalysisRunRepository;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class OrchestrationEstimateFreshnessTest {
    final AnalysisRunRepository repository = mock(AnalysisRunRepository.class);
    final OrchestrationFacade facade = new OrchestrationFacade(null, repository, null, null);

    @Test
    void standaloneEstimateDoesNotRequireRun() {
        var id = UUID.randomUUID();
        when(repository.findByChangeRequestId(id)).thenReturn(Optional.empty());
        assertThat(facade.hasInvalidatedImpact(id)).isFalse();
    }

    @Test
    void detectsInvalidatedUpstreamAndRunningOrFailedRetry() {
        var id = UUID.randomUUID();
        var run = AnalysisRun.create(UUID.randomUUID(), id, UUID.randomUUID(), OffsetDateTime.now());
        when(repository.findByChangeRequestId(id)).thenReturn(Optional.of(run));
        assertThat(facade.hasInvalidatedImpact(id)).isFalse();
        var agent = run.agent(AgentType.AGENT3);
        ReflectionTestUtils.setField(agent, "status", AgentStatus.RUNNING);
        assertThat(facade.hasInvalidatedImpact(id)).isTrue();
        ReflectionTestUtils.setField(agent, "status", AgentStatus.COMPLETED);
        ReflectionTestUtils.setField(agent, "currentResultId", "a3-current");
        assertThat(facade.hasInvalidatedImpact(id)).isFalse();
        ReflectionTestUtils.setField(agent, "status", AgentStatus.FAILED);
        assertThat(facade.hasInvalidatedImpact(id)).isTrue();
        ReflectionTestUtils.setField(agent, "status", AgentStatus.COMPLETED);
        ReflectionTestUtils.setField(run.agent(AgentType.AGENT2), "currentResultId", "a2-current");
        run.markAgentStale(AgentType.AGENT2);
        assertThat(facade.hasInvalidatedImpact(id)).isTrue();
    }
}
