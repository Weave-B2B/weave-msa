package com.weave.run.facade;

import com.weave.run.dto.orchestration.OrchestrationDtos.TriggerRequest;
import com.weave.run.entity.AgentStatus;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.service.OrchestrationBridgeService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 다른 파트(mail 등)가 오케스트레이션을 시작하는 진입점 */
@Component
@RequiredArgsConstructor
public class OrchestrationFacade {

    private final OrchestrationBridgeService orchestrationBridgeService;
    private final AnalysisRunRepository analysisRunRepository;

    /** 변경 요청에 분석 Run이 이미 있는지 (Run은 CR당 1개) */
    @Transactional(readOnly = true)
    public boolean hasRun(UUID changeRequestId) {
        return analysisRunRepository.findByChangeRequestId(changeRequestId).isPresent();
    }

    /** 단독 산정에는 Run이 없어도 된다. 진행 중이거나 무효화된 총괄 결과는 미리보기에 쓰지 않는다. */
    @Transactional(readOnly = true)
    public boolean hasInvalidatedImpact(UUID changeRequestId) {
        return analysisRunRepository.findByChangeRequestId(changeRequestId)
                .map(run -> run.getAgents().stream().anyMatch(agent -> agent.isStale()
                        || agent.getStatus() == AgentStatus.RUNNING
                        || (agent.getStatus() == AgentStatus.FAILED
                            && agent.getCurrentResultId() != null)))
                .orElse(false);
    }

    /** 기본 단가표로 Run을 만들고 전체 자동 실행한다 */
    public UUID start(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        return orchestrationBridgeService
                .startOrchestration(projectId, changeRequestId, actorMemberId, new TriggerRequest(null, true))
                .runId();
    }
}
