package com.weave.run.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.common.dto.ChangeRequestAction;
import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.common.facade.CommonFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.client.AiOrchestrationClient;
import com.weave.run.dto.orchestration.OrchestrationDtos.CreateRunPayload;
import com.weave.run.dto.orchestration.OrchestrationDtos.OrchestrationView;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorViewResponse;
import com.weave.run.dto.orchestration.OrchestrationDtos.TriggerRequest;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.RunResult;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunResultRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 프론트엔드와 AI 서버 간의 오케스트레이션(Agent 1 -> Agent 2 -> Agent 3)을 조율하고 트리거하는 브릿지 서비스.
 */
@Service
@RequiredArgsConstructor
public class OrchestrationBridgeService {

    private static final Logger log = LoggerFactory.getLogger(OrchestrationBridgeService.class);
    private static final String DEFAULT_RATE_CARD = "RC-SYNTH-2026H2-v1";

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final AnalysisRunRepository analysisRunRepository;
    private final RunResultRepository runResultRepository;
    private final CommonFacade commonFacade;
    private final AiOrchestrationClient aiOrchestrationClient;
    private final ObjectMapper objectMapper;

    /**
     * 오케스트레이션 시작/실행 트리거
     */
    @Transactional
    public OrchestrationView startOrchestration(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            TriggerRequest request
    ) {
        validateAccess(projectId, changeRequestId, actorMemberId);

        ChangeRequest cr = changeRequestRepository.findById(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다."));

        List<RequestSource> sources = requestSourceRepository.findAllByChangeRequestId(changeRequestId);
        if (sources.isEmpty()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "원문(RequestSource)이 없는 변경 요청은 분석할 수 없습니다.");
        }
        RequestSource latestSource = sources.get(sources.size() - 1);

        String rateCardId = (request != null && request.rateCardId() != null && !request.rateCardId().isBlank())
                ? request.rateCardId().trim()
                : DEFAULT_RATE_CARD;

        // 1. AI 서버 POST /api/v2/runs 호출하여 Run 생성 또는 기존 확인
        CreateRunPayload createPayload = new CreateRunPayload(
                projectId.toString(),
                changeRequestId.toString(),
                Agent1Request.of(
                        changeRequestId.toString(),
                        projectId.toString(),
                        cr.getChangeRequestTitle(),
                        1,
                        latestSource.getRequestOriginalText(),
                        latestSource.getReceivedAt().toString(),
                        List.of()
                ),
                rateCardId
        );

        JsonNode runState = aiOrchestrationClient.createRun(actorMemberId, createPayload);
        String runIdStr = runState.path("run_id").asText();
        int revision = runState.path("state_revision").asInt(0);

        // 2. 자동 실행 또는 단계 실행
        SupervisorViewResponse supervisorView;
        boolean autoExecute = request == null || request.autoExecute();
        if (autoExecute) {
            log.info("오케스트레이션 전체 자동 실행 시작: runId={}", runIdStr);
            supervisorView = aiOrchestrationClient.executeSupervisor(actorMemberId, runIdStr, revision);
        } else {
            log.info("오케스트레이션 1단계 실행 시작: runId={}", runIdStr);
            supervisorView = aiOrchestrationClient.stepSupervisor(actorMemberId, runIdStr, revision);
        }

        UUID runId = UUID.fromString(runIdStr);
        return buildOrchestrationView(runId, supervisorView);
    }

    /**
     * 현재 오케스트레이션 상태 및 결과 조회
     */
    @Transactional(readOnly = true)
    public OrchestrationView getStatus(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        validateAccess(projectId, changeRequestId, actorMemberId);

        AnalysisRun run = analysisRunRepository.findByChangeRequestId(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "해당 변경 요청의 분석 Run이 존재하지 않습니다."));

        SupervisorViewResponse supervisorView = aiOrchestrationClient.getSupervisorView(
                actorMemberId, run.getRunId().toString()
        );

        return buildOrchestrationView(run.getRunId(), supervisorView);
    }

    /**
     * 1단계 실행 (Step)
     */
    @Transactional
    public OrchestrationView step(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            int expectedStateRevision
    ) {
        validateAccess(projectId, changeRequestId, actorMemberId);

        AnalysisRun run = analysisRunRepository.findByChangeRequestId(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "해당 변경 요청의 분석 Run이 존재하지 않습니다."));

        SupervisorViewResponse supervisorView = aiOrchestrationClient.stepSupervisor(
                actorMemberId, run.getRunId().toString(), expectedStateRevision
        );

        return buildOrchestrationView(run.getRunId(), supervisorView);
    }

    private void validateAccess(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
    }

    private OrchestrationView buildOrchestrationView(UUID runId, SupervisorViewResponse supervisor) {
        Map<String, Object> agentStates = new LinkedHashMap<>();
        if (supervisor.state() != null && supervisor.state().agents() != null) {
            supervisor.state().agents().forEach((k, v) -> {
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("status", v.status());
                s.put("currentResultId", v.currentResultId());
                s.put("resultRevision", v.resultRevision());
                s.put("stale", v.stale());
                agentStates.put(k, s);
            });
        }

        // 백엔드 DB에 커밋된 결과들 추출
        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, Object> latestScopeAnalysis = new LinkedHashMap<>();
        Map<String, Object> estimateSummary = new LinkedHashMap<>();

        // 1) Agent 1 결과에서 items 추출
        SupervisorViewResponse.AgentState a1State = supervisor.state() != null && supervisor.state().agents() != null
                ? supervisor.state().agents().get("agent1") : null;
        if (a1State != null && a1State.currentResultId() != null) {
            Optional<RunResult> a1Res = runResultRepository.findByRunIdAndResultId(runId, a1State.currentResultId());
            a1Res.ifPresent(r -> {
                try {
                    JsonNode node = objectMapper.readTree(r.getResultPayload());
                    if (node.has("items") && node.get("items").isArray()) {
                        for (JsonNode it : node.get("items")) {
                            items.add(objectMapper.convertValue(it, new TypeReference<Map<String, Object>>() {}));
                        }
                    }
                } catch (Exception e) {
                    log.warn("Agent 1 결과 파싱 실패: {}", e.getMessage());
                }
            });
        }

        // 2) Agent 2 결과에서 범위 및 근거 추출
        SupervisorViewResponse.AgentState a2State = supervisor.state() != null && supervisor.state().agents() != null
                ? supervisor.state().agents().get("agent2") : null;
        if (a2State != null && a2State.currentResultId() != null) {
            Optional<RunResult> a2Res = runResultRepository.findByRunIdAndResultId(runId, a2State.currentResultId());
            a2Res.ifPresent(r -> {
                try {
                    JsonNode node = objectMapper.readTree(r.getResultPayload());
                    latestScopeAnalysis.putAll(objectMapper.convertValue(node, new TypeReference<Map<String, Object>>() {}));
                } catch (Exception e) {
                    log.warn("Agent 2 결과 파싱 실패: {}", e.getMessage());
                }
            });
        }

        // 3) Agent 3 결과에서 공수/견적 요약 추출
        SupervisorViewResponse.AgentState a3State = supervisor.state() != null && supervisor.state().agents() != null
                ? supervisor.state().agents().get("agent3") : null;
        if (a3State != null && a3State.currentResultId() != null) {
            Optional<RunResult> a3Res = runResultRepository.findByRunIdAndResultId(runId, a3State.currentResultId());
            a3Res.ifPresent(r -> {
                try {
                    JsonNode node = objectMapper.readTree(r.getResultPayload());
                    if (node.has("totals")) {
                        estimateSummary.putAll(objectMapper.convertValue(node.get("totals"), new TypeReference<Map<String, Object>>() {}));
                    }
                    if (node.has("estimates")) {
                        estimateSummary.put("estimates", objectMapper.convertValue(node.get("estimates"), new TypeReference<List<Object>>() {}));
                    }
                } catch (Exception e) {
                    log.warn("Agent 3 결과 파싱 실패: {}", e.getMessage());
                }
            });
        }

        return new OrchestrationView(
                runId,
                supervisor.status(),
                supervisor.action(),
                supervisor.reason(),
                supervisor.state() != null ? supervisor.state().stateRevision() : 0,
                agentStates,
                supervisor.questions() != null ? supervisor.questions() : List.of(),
                supervisor.documents() != null ? supervisor.documents() : Map.of(),
                items,
                latestScopeAnalysis,
                estimateSummary
        );
    }
}
