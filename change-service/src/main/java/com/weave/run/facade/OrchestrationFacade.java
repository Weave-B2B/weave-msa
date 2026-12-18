package com.weave.run.facade;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.run.dto.orchestration.OrchestrationDtos.TriggerRequest;
import com.weave.run.entity.AgentStatus;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.service.OrchestrationBridgeService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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

    /** 변경 요청별 실행 상태 이름 (QUEUED·RUNNING·WAITING_INPUT·WAITING_PM_REVIEW·COMPLETED·FAILED). 실행이 없으면 빠진다 */
    @Transactional(readOnly = true)
    public Map<UUID, String> runStatuses(Collection<UUID> changeRequestIds) {
        if (changeRequestIds.isEmpty()) {
            return Map.of();
        }
        return analysisRunRepository.findStatuses(changeRequestIds).stream()
                .collect(Collectors.toMap(AnalysisRunRepository.RunStatusView::getChangeRequestId,
                        view -> view.getStatus().name(), (first, ignored) -> first));
    }

    /** 고객 답장 발송 전 확인: 끝나지 않은 할 일(todos, status != done). Run이 없으면 빈 목록 (#208) */
    public List<JsonNode> openTodos(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        if (analysisRunRepository.findByChangeRequestId(changeRequestId).isEmpty()) {
            return List.of();
        }
        List<JsonNode> todos = orchestrationBridgeService.getStatus(projectId, changeRequestId, actorMemberId).todos();
        return todos == null ? List.of()
                : todos.stream().filter(todo -> !"done".equals(todo.path("status").asText())).toList();
    }

    /** 변경 요청 삭제: 대기·진행 중인 실행을 멈춘다. 호출자 트랜잭션 안에서 실행한다 */
    @Transactional
    public boolean stopActiveRun(UUID changeRequestId) {
        return analysisRunRepository.findForUpdateByChangeRequestId(changeRequestId)
                .map(run -> run.cancelIfActive(OffsetDateTime.now(ZoneOffset.UTC)))
                .orElse(false);
    }

    /** 기본 단가표로 Run을 만들고 전체 자동 실행한다 */
    public UUID start(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        return orchestrationBridgeService
                .startOrchestration(projectId, changeRequestId, actorMemberId, new TriggerRequest(null, true))
                .runId();
    }
}
