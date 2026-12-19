package com.weave.run.facade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.run.dto.orchestration.OrchestrationDtos.TriggerRequest;
import com.weave.run.entity.AgentStatus;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunResult;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunResultRepository;
import com.weave.run.service.OrchestrationBridgeService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 다른 파트(mail 등)가 오케스트레이션을 시작하는 진입점 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrchestrationFacade {

    private final OrchestrationBridgeService orchestrationBridgeService;
    private final AnalysisRunRepository analysisRunRepository;
    private final RunResultRepository runResultRepository;
    private final ObjectMapper objectMapper;

    /** 목록 카드 항목 (요청 항목 ID·내용·유형) */
    public record ItemRef(UUID requestItemId, String content, String itemType) {}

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

    /**
     * 요청 항목 ID → AI 화면과 같은 항목 번호(Agent 1 결과의 display_no).
     * AI 화면과 같은 짝짓기(항목 유형·내용 1:1)를 쓴다. 실행·결과가 없거나 짝이 없는 항목은 빠진다.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> displayNos(Map<UUID, List<ItemRef>> itemsByChangeRequest) {
        if (itemsByChangeRequest.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> numbers = new HashMap<>();
        for (var run : analysisRunRepository.findWithAgentsByChangeRequestIds(itemsByChangeRequest.keySet())) {
            List<ItemRef> items = itemsByChangeRequest.getOrDefault(run.getChangeRequestId(), List.of());
            String resultId = run.getAgents().stream().filter(agent -> agent.getAgentType() == AgentType.AGENT1)
                    .map(agent -> agent.getCurrentResultId()).findFirst().orElse(null);
            if (items.isEmpty() || resultId == null) {
                continue;
            }
            runResultRepository.findByRunIdAndResultId(run.getRunId(), resultId)
                    .filter(result -> result.getExecutionStatus() != ResultExecutionStatus.FAILED)
                    .map(RunResult::getResultPayload)
                    .ifPresent(payload -> match(payload, items, numbers));
        }
        return numbers;
    }

    private void match(String payload, List<ItemRef> items, Map<UUID, String> numbers) {
        JsonNode runItems;
        try {
            runItems = objectMapper.readTree(payload).path("items");
        } catch (Exception e) {
            log.warn("Agent 1 결과 파싱 실패: {}", e.getMessage());
            return;
        }
        List<ItemRef> remaining = new ArrayList<>(items);
        for (JsonNode item : runItems) {
            String no = item.path("display_no").asText("");
            String text = item.path("text").asText("").trim();
            if (no.isBlank() || text.isBlank()) {
                continue;
            }
            String type = item.path("item_type").asText("");
            String itemType = type.isBlank() ? "function" : type.trim();
            for (var it = remaining.iterator(); it.hasNext(); ) {
                var candidate = it.next();
                if (text.equals(candidate.content()) && itemType.equalsIgnoreCase(candidate.itemType())) {
                    numbers.put(candidate.requestItemId(), no);
                    it.remove();
                    break;
                }
            }
        }
    }

    /**
     * 목록 표시용 실행 상태: runStatuses와 같고, 진행 상태로 남아 있지만 AI가 보류하고 멈춘 실행은 HELD
     * (담당자 판단·확인 대기. 실제 분석 중으로 보이지 않게 한다)
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> listRunStatuses(Collection<UUID> changeRequestIds) {
        Map<UUID, String> statuses = runStatuses(changeRequestIds);
        if (statuses.isEmpty()) {
            return statuses;
        }
        Map<UUID, String> result = new HashMap<>(statuses);
        analysisRunRepository.findHeldChangeRequestIds(changeRequestIds).forEach(id -> result.put(id, "HELD"));
        return result;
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
