package com.weave.run.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.util.BusinessTime;
import com.weave.run.integration.RunProjectGateway.RateCardView;
import com.weave.run.integration.RunProjectGateway;
import com.weave.run.client.AiOrchestrationClient;
import com.weave.run.dispatch.OrchestrationDispatcher;
import com.weave.run.dto.RunDtos.RunInputsView;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.dto.RunDtos.UpdateCalculationContextRequest;
import com.weave.run.dto.RunProgressDtos.ProgressEventView;
import com.weave.run.dto.RunProgressDtos.RunProgressResponse;
import com.weave.run.dto.orchestration.OrchestrationDtos.CreateRunPayload;
import com.weave.run.dto.orchestration.OrchestrationDtos.OrchestrationView;
import com.weave.run.dto.orchestration.OrchestrationDtos.ReanalyzeRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.RecalculateRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorViewResponse;
import com.weave.run.dto.orchestration.OrchestrationDtos.TriggerRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.ReviewRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.ResumeRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorAnswerPayload;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorReviewPayload;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorResumePayload;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.RunResult;
import com.weave.run.entity.RunStatus;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunResultRepository;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Propagation;
import lombok.RequiredArgsConstructor;

/**
 * 프론트엔드와 AI 서버 간의 오케스트레이션(Agent 1 -> Agent 2 -> Agent 3)을 조율하고 트리거하는 브릿지 서비스.
 */
@Service
@RequiredArgsConstructor
public class OrchestrationBridgeService {

    private static final Logger log = LoggerFactory.getLogger(OrchestrationBridgeService.class);

    private final ChangeRequestFacade changeRequestFacade;
    private final AnalysisRunRepository analysisRunRepository;
    private final RunResultRepository runResultRepository;
    private final RunAuthorizationGateway authorizationGateway;
    private final RunProjectGateway projectFacade;
    private final RunStateService runStateService;
    private final AiOrchestrationClient aiOrchestrationClient;
    private final ObjectMapper objectMapper;
    private final OrchestrationDispatcher orchestrationDispatcher;
    private final RunCoordinationService runCoordinationService;
    private final com.weave.scope.facade.ScopeFacade scopeFacade;
    private final PlatformTransactionManager transactionManager;
    private int continuationDispatchGraceSeconds = 180;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.weave.estimate.facade.EstimateFacade estimateFacade;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RunProgressService runProgressService;

    @org.springframework.beans.factory.annotation.Autowired
    void setContinuationDispatchGraceSeconds(
            @org.springframework.beans.factory.annotation.Value("${app.ai.continuation-dispatch-grace-seconds:180}")
            int continuationDispatchGraceSeconds) {
        this.continuationDispatchGraceSeconds = continuationDispatchGraceSeconds;
    }

    /**
     * 오케스트레이션 시작/실행 트리거
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView startOrchestration(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            TriggerRequest request
    ) {
        validateAnalysisAccess(projectId, changeRequestId, actorMemberId);

        ChangeRequestSourceContext cr = changeRequestFacade.getLatestSourceContext(changeRequestId);
        if (!cr.hasSource()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "원문(RequestSource)이 없는 변경 요청은 분석할 수 없습니다.");
        }
        changeRequestFacade.ensureCurrentReviewVersion(projectId, changeRequestId, actorMemberId);

        RateCardView effectiveRateCard = resolveEffectiveRateCard(
                projectId, request == null ? null : request.rateCardId());
        String rateCardId = effectiveRateCard.rateCardVersionId().toString();

        UUID baselineId = projectFacade.getCurrentBaselineId(projectId);
        if (baselineId == null) {
            throw new BusinessException(GlobalErrorCode.CONFLICT,
                    "프로젝트에 유효한 활성 기준선이 없습니다. 기준선을 먼저 확정하세요.");
        }
        var baselineSummary = projectFacade.getBaselineSummary(baselineId);
        String baselineAsOf = baselineSummary != null && baselineSummary.baselineEffectiveDate() != null
                ? baselineSummary.baselineEffectiveDate().toString()
                : null;

        // 1. AI 서버 POST /api/v2/runs 호출하여 Run 생성 또는 기존 확인
        CreateRunPayload createPayload = new CreateRunPayload(
                projectId.toString(),
                changeRequestId.toString(),
                Agent1Request.of(
                        changeRequestId.toString(),
                        projectId.toString(),
                        cr.changeRequestTitle(),
                        1,
                        cr.originalText(),
                        cr.receivedAt().toString(),
                        List.of(),
                        baselineId.toString(),
                        baselineAsOf
                ),
                rateCardId
        );

        JsonNode runState = aiOrchestrationClient.createRun(actorMemberId, createPayload);
        String runIdStr = runState.path("run_id").asText();
        int revision = runState.path("state_revision").asInt(0);
        UUID runId = UUID.fromString(runIdStr);

        // 기존 미완료 Run의 계산 컨텍스트가 현재 단가표와 다르면 명시적 계산 컨텍스트 리비전을 추가한다.
        Optional<RunSnapshot> existingRun = readRunById(runId);
        if (existingRun.isPresent() && existingRun.get().getStatus() != RunStatus.COMPLETED) {
            RunInputsView currentInputs = runStateService.getInputs(actorMemberId, runId);
            if (currentInputs.calculationContext() == null || !rateCardId.equals(currentInputs.rateCardId())) {
                revision = applyCalculationContextUpdate(projectId, runId, actorMemberId,
                        existingRun.get().getStateRevision(), rateCardId, "현재 유효 단가표 반영", false);
            } else if (existingRun.get().getStatus() == RunStatus.FAILED) {
                // 기존 실패 실행을 시작 버튼으로 다시 요청해도 동일한 재개 검사를 통과해야 한다.
                revision = Math.toIntExact(runCoordinationService.resumeRun(actorMemberId, runId,
                        new com.weave.run.dto.RunCoordinationDtos.ResumeRunRequest(
                                (long) revision, "start-resume-" + UUID.randomUUID(), actorMemberId.toString())).stateRevision());
            }
        }

        // 2. 자동 실행 또는 단계 실행
        SupervisorViewResponse supervisorView;
        // 비동기 모드에서는 화면이 단계 실행을 요청해도 실행을 AI에 맡긴다 (실행을 이끄는 것은 AI 워커)
        boolean autoExecute = request == null || request.autoExecute() || orchestrationDispatcher.async();
        if (autoExecute) {
            log.info("오케스트레이션 전체 자동 실행 시작: runId={}, rateCardId={}", runIdStr, rateCardId);
            supervisorView = execute(actorMemberId, runId, revision);
        } else {
            log.info("오케스트레이션 1단계 실행 시작: runId={}, rateCardId={}", runIdStr, rateCardId);
            supervisorView = aiOrchestrationClient.stepSupervisor(actorMemberId, runIdStr, revision);
        }

        return buildOrchestrationView(runId, supervisorView);
    }

    /**
     * 새 유효 단가표(또는 지정 단가표)와 현재 승인 엑셀로 기존 Run의 계산 컨텍스트를 갱신하고 재산정한다.
     * Agent 1·2 결과는 그대로 재사용하며 Agent 3·문서 생성만 다시 수행한다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView recalculateWithRateCard(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            RecalculateRequest request
    ) {
        validateAnalysisAccess(projectId, changeRequestId, actorMemberId);

        RunSnapshot run = readRunByChangeRequestId(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND,
                        "해당 변경 요청의 분석 Run이 존재하지 않습니다."));
        if (!run.getProjectId().equals(projectId)) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "프로젝트에 속하지 않는 분석 Run입니다.");
        }
        String requestedRateCard = request == null ? null : request.rateCardId();
        if (request != null && Boolean.TRUE.equals(request.preserveRateCard())) {
            if (request.expectedStateRevision() == null || requestedRateCard != null) {
                throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "기존 단가표 유지에는 실행 리비전이 필요합니다.");
            }
            requestedRateCard = runStateService.getInputs(actorMemberId, run.getRunId()).rateCardId();
            if (requestedRateCard == null || requestedRateCard.isBlank()) {
                throw new BusinessException(GlobalErrorCode.CONFLICT, "기존 산정의 단가표를 확인할 수 없습니다.");
            }
        }
        RateCardView effectiveRateCard = resolveEffectiveRateCard(projectId, requestedRateCard);
        String rateCardId = effectiveRateCard.rateCardVersionId().toString();
        String reason = request != null && request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim()
                : "새 단가표로 재산정";

        int nextRevision = applyCalculationContextUpdate(
                projectId, run.getRunId(), actorMemberId,
                request != null && request.expectedStateRevision() != null ? request.expectedStateRevision() : run.getStateRevision(),
                rateCardId, reason, request != null && Boolean.TRUE.equals(request.preserveRateCard()));

        boolean autoExecute = request == null || !Boolean.FALSE.equals(request.autoExecute()) || orchestrationDispatcher.async();
        SupervisorViewResponse supervisorView = autoExecute
                ? execute(actorMemberId, run.getRunId(), nextRevision)
                : aiOrchestrationClient.stepSupervisor(actorMemberId, run.getRunId().toString(), nextRevision);
        return buildOrchestrationView(run.getRunId(), supervisorView);
    }

    private int applyCalculationContextUpdate(
            UUID projectId,
            UUID runId,
            UUID actorMemberId,
            long expectedRevision,
            String rateCardId,
            String reason,
            boolean requireWorkbook
    ) {
        var workbook = projectFacade.findCurrentImpactWorkbook(projectId).orElse(null);
        if (requireWorkbook && workbook == null) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "현재 승인된 일정·공수 자료가 없습니다. 자료를 승인한 뒤 재산정해 주세요.");
        }
        StateChangeReceipt receipt = runStateService.updateCalculationContext(
                actorMemberId,
                runId,
                new UpdateCalculationContextRequest(
                        expectedRevision,
                        "calc-ctx-" + UUID.randomUUID(),
                        rateCardId,
                        workbook == null ? null : workbook.documentVersionId(),
                        workbook == null ? null : workbook.sha256(),
                        reason,
                        actorMemberId
                )
        );
        // 계산 기준 갱신은 FAILED 상태를 해제하지 않는다. 명시적 재산정 요청에서는
        // 기존 재개 규칙(질문·점유·호출 한도)을 통과한 뒤에만 워커를 실행한다.
        if (receipt.status() == RunStatus.FAILED) {
            receipt = runCoordinationService.resumeRun(actorMemberId, runId,
                    new com.weave.run.dto.RunCoordinationDtos.ResumeRunRequest(
                            receipt.stateRevision(), "recalculate-resume-" + UUID.randomUUID(), actorMemberId.toString()));
        }
        return Math.toIntExact(receipt.stateRevision());
    }

    private RateCardView resolveEffectiveRateCard(UUID projectId, String requestedRateCardId) {
        if (requestedRateCardId != null && !requestedRateCardId.isBlank()) {
            UUID rateCardUuid;
            try {
                rateCardUuid = UUID.fromString(requestedRateCardId.trim());
            } catch (IllegalArgumentException e) {
                throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                        "단가표는 실제 프로젝트 단가표 UUID로 지정해야 합니다: " + requestedRateCardId);
            }
            RateCardView card = projectFacade.findRateCardById(projectId, rateCardUuid)
                    .orElseThrow(() -> new BusinessException(GlobalErrorCode.CONFLICT,
                            "프로젝트에 속한 단가표를 찾을 수 없습니다: " + requestedRateCardId));
            if (card.rateEffectiveDate() != null && card.rateEffectiveDate().isAfter(BusinessTime.today())) {
                throw new BusinessException(GlobalErrorCode.CONFLICT,
                        "적용 시작일(" + card.rateEffectiveDate() + ")이 미래인 예약 단가표는 현재 산정에 사용할 수 없습니다.");
            }
            return card;
        }
        return projectFacade.findCurrentRateCard(projectId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.CONFLICT,
                        "프로젝트에 유효한 현재 단가표가 없습니다. 단가표를 먼저 등록하세요."));
    }

    /**
     * 현재 오케스트레이션 상태 및 결과 조회
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView getStatus(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        validateAccess(projectId, changeRequestId, actorMemberId);
        RunSnapshot run = readRunByChangeRequestId(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "해당 변경 요청의 분석 Run이 존재하지 않습니다."));
        if (!projectId.equals(run.getProjectId())) throw new BusinessException(GlobalErrorCode.NOT_FOUND);
        UUID runId = run.getRunId();
        SupervisorViewResponse supervisorView = aiOrchestrationClient.getSupervisorView(actorMemberId, runId.toString());
        return buildOrchestrationView(runId, supervisorView, run);
    }

    /**
     * 상세 실행 로그 증분 조회 (afterSeq 이후 이벤트)
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public RunProgressResponse getProgress(UUID projectId, UUID changeRequestId, UUID actorMemberId, long afterSeq) {
        validateAccess(projectId, changeRequestId, actorMemberId);
        RunSnapshot run = readRunByChangeRequestId(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "해당 변경 요청의 분석 Run이 존재하지 않습니다."));
        if (!projectId.equals(run.getProjectId())) throw new BusinessException(GlobalErrorCode.NOT_FOUND);
        UUID runId = run.getRunId();
        if (runProgressService == null) {
            return new RunProgressResponse(runId, afterSeq, List.of());
        }
        return runProgressService.listAfter(runId, afterSeq);
    }

    /**
     * 1단계 실행 (Step)
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView step(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            int expectedStateRevision
    ) {
        validateAnalysisAccess(projectId, changeRequestId, actorMemberId);

        RunSnapshot run = readRunByChangeRequestId(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "해당 변경 요청의 분석 Run이 존재하지 않습니다."));
        if (orchestrationDispatcher.async()) {
            // 단계를 화면이 하나씩 실행하지 않는다. 멈춰 있으면 이어 실행을 맡긴다
            return continueRun(projectId, changeRequestId, actorMemberId);
        }

        SupervisorViewResponse supervisorView = aiOrchestrationClient.stepSupervisor(
                actorMemberId, run.getRunId().toString(), expectedStateRevision
        );

        return buildOrchestrationView(run.getRunId(), supervisorView);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView answer(UUID projectId, UUID changeRequestId, UUID actor, AnswerRequest request) {
        UUID runId = requireRun(projectId, changeRequestId, actor);
        authorizationGateway.assertCanAnalyzeChangeRequest(actor, projectId);
        if ((request.supplementOr() && request.runId() == null)
                || (request.runId() != null && !request.runId().equals(runId))) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "분석 실행이 변경되었습니다. 최신 질문을 확인해 주세요.");
        }
        var response = aiOrchestrationClient.answerSupervisor(actor, runId.toString(),
                new SupervisorAnswerPayload(request.expectedStateRevision(), request.operationId(),
                        request.questionId(), request.answer(), request.disposition(), request.supplementOr()));
        return buildOrchestrationView(runId, continueIfReady(actor, runId, response));
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView review(UUID projectId, UUID changeRequestId, UUID actor, ReviewRequest request) {
        UUID runId = requireRun(projectId, changeRequestId, actor);
        authorizationGateway.assertCanApprove(actor, projectId);
        var current = aiOrchestrationClient.getSupervisorView(actor, runId.toString());
        if (current.state() == null || current.state().stateRevision() != request.expectedStateRevision()
                || current.reviewBundle() == null) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "검토 대상이 변경되었습니다. 최신 결과를 확인해주세요.");
        }
        // 브라우저가 보낸 문안/금액으로 승인하지 않고 서버의 현재 검토 번들을 사용한다.
        var response = aiOrchestrationClient.reviewSupervisor(actor, runId.toString(),
                new SupervisorReviewPayload(request.expectedStateRevision(), request.operationId(),
                        current.reviewBundle(), request.decision()));
        return buildOrchestrationView(runId, response);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView resume(UUID projectId, UUID changeRequestId, UUID actor, ResumeRequest request) {
        UUID runId = requireRun(projectId, changeRequestId, actor);
        authorizationGateway.assertCanAnalyzeChangeRequest(actor, projectId);
        var response = aiOrchestrationClient.resumeSupervisor(actor, runId.toString(),
                new SupervisorResumePayload(request.expectedStateRevision(), request.operationId()));
        return buildOrchestrationView(runId, continueIfReady(actor, runId, response));
    }

    private SupervisorViewResponse continueIfReady(UUID actor, UUID runId, SupervisorViewResponse response) {
        if (!Boolean.TRUE.equals(response.answerReplayed()) && "ready".equals(response.status()) && response.state() != null
                && "RUNNING".equals(response.state().status())) {
            return execute(actor, runId, response.state().stateRevision());
        }
        return response;
    }

    /**
     * 다음 질문·보류·최종 검토 대기까지 실행한다. 비동기 모드면 AI에 이어 실행을 맡기고 현재 상태를 바로 돌려준다
     * (화면은 상태 조회로 진행을 확인한다). 화면을 닫거나 백엔드 응답이 끊겨도 실행은 계속된다.
     */
    private SupervisorViewResponse execute(UUID actor, UUID runId, int revision) {
        UUID generation = runCoordinationService.ensureContinuation(actor, runId);
        if (!orchestrationDispatcher.async()) {
            return aiOrchestrationClient.executeSupervisor(actor, runId.toString(), revision);
        }
        orchestrationDispatcher.dispatch(actor, runId, revision);
        if (orchestrationDispatcher.durable()) {
            runCoordinationService.markContinuationDispatched(runId, generation, continuationDispatchGraceSeconds);
        }
        log.info("오케스트레이션 이어 실행 요청: runId={}, revision={}", runId, revision);
        return aiOrchestrationClient.getSupervisorView(actor, runId.toString());
    }

    /**
     * PM의 'AI 재분석': 1차 결과(항목·범위 판단)는 두고 PM이 바꾼 내용(답변·판단 등)을 반영해
     * 영향 산정·문서 초안부터 다시 만든다. 실행은 AI에 맡기고 바로 돌아온다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView reanalyze(UUID projectId, UUID changeRequestId, UUID actor) {
        return reanalyze(projectId, changeRequestId, actor, null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView reanalyze(UUID projectId, UUID changeRequestId, UUID actor, ReanalyzeRequest request) {
        UUID runId = requireRun(projectId, changeRequestId, actor);
        authorizationGateway.assertCanAnalyzeChangeRequest(actor, projectId);
        RunSnapshot run = readRunById(runId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "분석 Run을 찾을 수 없습니다."));
        List<String> conditionalItemIds = request != null ? request.conditionalItemIds() : null;
        Map<UUID, String> judgments = confirmedJudgments(changeRequestId);
        var receipt = conditionalItemIds == null
                ? runCoordinationService.reanalyze(actor, runId, run.getStateRevision(), "reanalyze-" + UUID.randomUUID(), judgments)
                : runCoordinationService.reanalyze(actor, runId, run.getStateRevision(), "reanalyze-" + UUID.randomUUID(),
                        judgments, conditionalItemIds);
        return buildOrchestrationView(runId, execute(actor, runId, (int) receipt.stateRevision()));
    }

    /** 현재 검토 버전에서 PM이 확정한 항목별 범위 판단 (요청 항목 ID → in_scope·out_of_scope·unclear) */
    private Map<UUID, String> confirmedJudgments(UUID changeRequestId) {
        var current = changeRequestFacade.getCurrentReviewItems(changeRequestId);
        if (current == null || current.reviewVersionId() == null) {
            return Map.of();
        }
        Map<UUID, String> judgments = new LinkedHashMap<>();
        for (var judgment : scopeFacade.getConfirmedJudgments(current.reviewVersionId())) {
            if (judgment.scopeStatus() != null && judgment.pmJudgmentId() != null) {
                judgments.put(judgment.requestItemId(), judgment.scopeStatus().name().toLowerCase());
            }
        }
        return judgments;
    }

    /**
     * 이어 실행 요청을 다시 보낸다. 실행이 멈춘 것처럼 보일 때(큐 지연·서버 재시작) 화면에서 쓴다.
     * 질문·보류·검토 대기처럼 사람이 할 일이 남은 상태면 보내지 않는다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrchestrationView continueRun(UUID projectId, UUID changeRequestId, UUID actor) {
        UUID runId = requireRun(projectId, changeRequestId, actor);
        authorizationGateway.assertCanAnalyzeChangeRequest(actor, projectId);
        SupervisorViewResponse current = aiOrchestrationClient.getSupervisorView(actor, runId.toString());
        boolean idle = "ready".equals(current.status()) && current.state() != null
                && ("RUNNING".equals(current.state().status()) || "QUEUED".equals(current.state().status()));
        if (!idle) {
            return buildOrchestrationView(runId, current);
        }
        return buildOrchestrationView(runId, execute(actor, runId, current.state().stateRevision()));
    }

    private UUID requireRun(UUID projectId, UUID changeRequestId, UUID actor) {
        validateAccess(projectId, changeRequestId, actor);
        var run = readRunByChangeRequestId(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "분석 Run이 없습니다."));
        if (!run.getProjectId().equals(projectId)) throw new BusinessException(GlobalErrorCode.NOT_FOUND);
        return run.getRunId();
    }

    private Optional<RunSnapshot> readRunByChangeRequestId(UUID changeRequestId) {
        return readRunSnapshot(() -> analysisRunRepository.findByChangeRequestId(changeRequestId));
    }

    private Optional<RunSnapshot> readRunById(UUID runId) {
        return readRunSnapshot(() -> analysisRunRepository.findById(runId));
    }

    private Optional<RunSnapshot> readRunSnapshot(java.util.function.Supplier<Optional<AnalysisRun>> query) {
        var read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        // 인터페이스 선언 조회도 명시적 경계에서 끝내 연결을 반환하고 AI·다른 서비스에는 엔티티 대신 값만 넘긴다.
        return read.execute(status -> query.get().map(RunSnapshot::from));
    }

    @lombok.Value
    private static class RunSnapshot {
        UUID runId;
        UUID projectId;
        RunStatus status;
        long stateRevision;
        OffsetDateTime createdAt;
        UUID createdBy;

        static RunSnapshot from(AnalysisRun run) {
            return new RunSnapshot(run.getRunId(), run.getProjectId(), run.getStatus(), run.getStateRevision(),
                    run.getCreatedAt(), run.getCreatedBy());
        }
    }

    private void validateAnalysisAccess(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        validateAccess(projectId, changeRequestId, actorMemberId);
        authorizationGateway.assertCanAnalyzeChangeRequest(actorMemberId, projectId);
    }

    private void validateAccess(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        authorizationGateway.assertCanReadChangeRequest(actorMemberId, projectId);
    }

    /** 상업 조건(부가세·할인·할증) 변경분은 RunResult를 재작성하지 않고 최신 계산 스냅샷에서 반영한다. */
    private void overlayLatestPricing(UUID runId, JsonNode a3Node, Map<String, Object> estimateSummary) {
        if (estimateFacade == null || !a3Node.path("pricing").isObject()) return;
        try {
            Optional<AnalysisRun> run = analysisRunRepository.findById(runId);
            if (run.isEmpty()) return;
            CurrentReviewItems current = changeRequestFacade.getCurrentReviewItems(run.get().getChangeRequestId());
            if (current == null || current.reviewVersionId() == null) return;
            var summary = estimateFacade.getEstimateSummary(current.reviewVersionId(), null);
            if (summary != null && summary.pricing() != null
                    && estimateFacade.hasSameLaborBase(a3Node.path("pricing"), summary.pricing())) {
                estimateSummary.put("pricing", objectMapper.convertValue(summary.pricing(), Object.class));
            }
        } catch (RuntimeException e) {
            log.warn("최신 상업 조건 스냅샷 반영 생략: runId={}, {}", runId, e.getMessage());
        }
    }

    /** 총괄 항목 ID → 현재 검토 버전 요청 항목 ID. 검토 버전·Run이 없거나 조회에 실패하면 빈 값(화면은 판단 저장을 막는다) */
    private Map<String, String> requestItemIdsByRunItem(UUID runId) {
        try {
            Optional<AnalysisRun> run = analysisRunRepository.findById(runId);
            if (run.isEmpty()) {
                return Map.of();
            }
            CurrentReviewItems current = changeRequestFacade.getCurrentReviewItems(run.get().getChangeRequestId());
            if (current == null || current.reviewVersionId() == null) {
                return Map.of();
            }
            return runCoordinationService.runItemToReviewItemIds(run.get(), current.reviewVersionId());
        } catch (RuntimeException e) {
            log.warn("요청 항목 ID 매핑 실패: runId={}, {}", runId, e.getMessage());
            return Map.of();
        }
    }

    private OrchestrationView buildOrchestrationView(UUID runId, SupervisorViewResponse supervisor) {
        return buildOrchestrationView(runId, supervisor, readRunById(runId).orElse(null));
    }

    private OrchestrationView buildOrchestrationView(UUID runId, SupervisorViewResponse supervisor, RunSnapshot run) {
        String requesterName = resolveRequesterName(run);
        var read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        // 결과·agents 지연 로딩을 같은 읽기 경계에서 처리한다.
        return read.execute(status -> readOrchestrationView(runId, supervisor, run, requesterName));
    }

    private String resolveRequesterName(RunSnapshot run) {
        if (run == null || run.getCreatedBy() == null) {
            return null;
        }
        try {
            return authorizationGateway.findMemberName(run.getCreatedBy());
        } catch (BusinessException e) {
            log.debug("AI 작업 요청자 이름 조회 실패: runId={}", run.getRunId(), e);
            return null;
        }
    }

    // Expose only server-produced replacement metadata for the current result.
    private void attachMasking(Map<String, Object> state, RunResult result, String stage) {
        if (!"COMPLETED".equals(state.get("status")) && result.getExecutionStatus() != com.weave.run.entity.ResultExecutionStatus.FAILED) return;
        if (result.getAgentType() == null || !stage.equals(result.getAgentType().wire())) return;
        try {
            JsonNode report = objectMapper.readTree(result.getResultPayload()).at("/meta/debug/masking");
            String status = report.path("status").asText("");
            if (!List.of("CLEAR", "MASKED", "HELD", "OFF").contains(status)) return;
            if (result.getExecutionStatus() == com.weave.run.entity.ResultExecutionStatus.FAILED
                    && !"HELD".equals(status)) return;
            var output = objectMapper.createObjectNode().put("status", status);
            if ("MASKED".equals(status)) {
                var counts = output.putObject("counts");
                for (String type : List.of("PERSON", "EMAIL", "PHONE", "PRIVATE", "ORGANIZATION",
                        "ADDRESS", "UNIT_PRICE", "AMOUNT", "OMITTED")) {
                    var n = report.path("counts").path(type);
                    if (n.isInt() && n.intValue() > 0) counts.put(type, n.intValue());
                }
                var examples = output.putArray("examples");
                for (var sample : report.path("examples")) {
                    var marks = sample.path("marks");
                    if (!sample.path("digest").asText("").matches("[a-f0-9]{64}") || !marks.isArray()
                            || marks.isEmpty() || marks.size() > 80 || examples.size() == 12) continue;
                    boolean valid = true;
                    for (var mark : marks) {
                        if (!mark.isArray() || mark.size() != 3 || !mark.get(0).isInt() || !mark.get(1).isInt()
                                || !mark.get(2).isTextual() || !counts.has(mark.get(2).asText())) valid = false;
                    }
                    if (valid) examples.addObject().put("digest", sample.get("digest").asText()).set("marks", marks);
                }
            }
            if ("agent2".equals(stage) && report.path("queryStatus").isTextual()
                    && List.of("MASKED", "CLEAR", "HELD").contains(report.get("queryStatus").asText())) {
                output.put("queryStatus", report.get("queryStatus").asText());
            }
            state.put("masking", output);
        } catch (Exception ignored) {
            // Old or incomplete results have no verifiable report.
        }
    }

    private OrchestrationView readOrchestrationView(UUID runId, SupervisorViewResponse supervisor,
            RunSnapshot run, String requesterName) {
        Map<String, Object> agentStates = new LinkedHashMap<>();
        Map<String, Map<String, Object>> current = new LinkedHashMap<>();
        if (supervisor.state() != null && supervisor.state().agents() != null) {
            supervisor.state().agents().forEach((k, v) -> {
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("status", v.status());
                s.put("currentResultId", v.currentResultId());
                s.put("resultRevision", v.resultRevision());
                s.put("stale", v.stale());
                agentStates.put(k, s);
                if (!v.stale()) current.put(k, s);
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
                if (current.containsKey("agent1")) attachMasking(current.get("agent1"), r, "agent1");
                if (r.getExecutionStatus() == com.weave.run.entity.ResultExecutionStatus.FAILED) return;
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
        // 화면이 판단 저장에 쓸 검토 버전 요청 항목 ID. 서버와 같은 짝짓기(유형·내용, 1:1)를 써서 중복 연결을 막는다
        if (!items.isEmpty()) {
            Map<String, String> requestItemIds = requestItemIdsByRunItem(runId);
            items.forEach(item -> item.put("request_item_id", requestItemIds.get(String.valueOf(item.get("item_id")))));
        }

        // 2) Agent 2 결과에서 범위 및 근거 추출
        SupervisorViewResponse.AgentState a2State = supervisor.state() != null && supervisor.state().agents() != null
                ? supervisor.state().agents().get("agent2") : null;
        if (a2State != null && a2State.currentResultId() != null) {
            Optional<RunResult> a2Res = runResultRepository.findByRunIdAndResultId(runId, a2State.currentResultId());
            a2Res.ifPresent(r -> {
                if (current.containsKey("agent2")) attachMasking(current.get("agent2"), r, "agent2");
                if (r.getExecutionStatus() == com.weave.run.entity.ResultExecutionStatus.FAILED) return;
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
        if (a3State != null && a3State.currentResultId() != null && !a3State.stale()) {
            Optional<RunResult> a3Res = runResultRepository.findByRunIdAndResultId(runId, a3State.currentResultId());
            a3Res.ifPresent(r -> {
                if (current.containsKey("agent3")) attachMasking(current.get("agent3"), r, "agent3");
                if (r.getExecutionStatus() == com.weave.run.entity.ResultExecutionStatus.FAILED) return;
                try {
                    JsonNode node = objectMapper.readTree(r.getResultPayload());
                    if (node.has("totals")) {
                        estimateSummary.putAll(objectMapper.convertValue(node.get("totals"), new TypeReference<Map<String, Object>>() {}));
                    }
                    if (node.has("estimates")) {
                        estimateSummary.put("estimates", objectMapper.convertValue(node.get("estimates"), new TypeReference<List<Object>>() {}));
                    }
                    for (String field : List.of("pricing", "plan_detail", "impact_workbook", "work_activity")) {
                        if (node.hasNonNull(field)) estimateSummary.put(field, objectMapper.convertValue(node.get(field), Object.class));
                    }
                    overlayLatestPricing(runId, node, estimateSummary);
                    if (node.hasNonNull("status")) {
                        estimateSummary.put("resultStatus", node.get("status").asText());
                    }
                    JsonNode conditionalIds = node.path("source").path("conditional_item_ids");
                    if (conditionalIds.isArray()) {
                        estimateSummary.put("conditional_item_ids",
                                objectMapper.convertValue(conditionalIds, new TypeReference<List<String>>() {}));
                    }
                } catch (Exception e) {
                    log.warn("Agent 3 결과 파싱 실패: {}", e.getMessage());
                }
            });
        }

        String reason = supervisor.reason();
        String failureCode = null;
        if (supervisor.state() != null && "FAILED".equals(supervisor.state().status())) {
            var failure = runResultRepository.findFirstByRunIdAndExecutionStatusOrderByCreatedAtDesc(
                    runId, com.weave.run.entity.ResultExecutionStatus.FAILED);
            if (failure.isPresent()) {
                try {
                    String stage = failure.get().getAgentType().wire();
                    var failed = current.get(stage);
                    if (failed != null && "FAILED".equals(failed.get("status"))) {
                        attachMasking(failed, failure.get(), stage);
                    }
                    String code = objectMapper.readTree(failure.get().getResultPayload()).path("error").path("code").asText();
                    failureCode = code.isBlank() ? null : code;
                    if ("IMPACT_WORKBOOK_MISSING".equals(code)) {
                        reason = "일정·공수 원본 파일이 저장소에 없습니다. 원본을 복구한 뒤 다시 시도해 주세요.";
                    } else if ("IMPACT_WORKBOOK_CHANGED".equals(code)) {
                        reason = "일정·공수 자료가 변경되었습니다. 현재 승인 자료로 재산정해 주세요.";
                    }
                } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
                    // 알 수 없는 실패는 원래 안내를 유지한다.
                }
            }
        }
        Map<String, ProgressEventView> latestProgressByStage = safeLatestProgress(runId);
        return new OrchestrationView(
                runId,
                displayStatus(supervisor),
                supervisor.action(),
                reason,
                supervisor.state() != null ? supervisor.state().stateRevision() : 0,
                agentStates,
                supervisor.questions() != null ? supervisor.questions() : List.of(),
                supervisor.documents() != null ? supervisor.documents() : Map.of(),
                items,
                latestScopeAnalysis,
                estimateSummary,
                supervisor.assumptions() != null ? supervisor.assumptions() : List.of(),
                failureCode,
                run == null ? null : run.getCreatedAt(),
                run == null ? null : run.getCreatedBy(),
                requesterName,
                supervisor.todos() != null ? supervisor.todos() : List.of(),
                latestProgressByStage
        );
    }

    private Map<String, ProgressEventView> safeLatestProgress(UUID runId) {
        if (runProgressService == null) {
            return Map.of();
        }
        try {
            return runProgressService.latestByStage(runId);
        } catch (RuntimeException e) {
            log.debug("최신 진행 요약 조회 생략: runId={}, {}", runId, e.getMessage());
            return Map.of();
        }
    }

    /**
     * 비동기 모드에서 AI가 단계 사이에 있으면(ready) 화면에는 실행 중(running)으로 보인다.
     * 실행을 이끄는 것은 AI 워커이므로 화면이 단계를 직접 호출하지 않게 한다.
     */
    private String displayStatus(SupervisorViewResponse supervisor) {
        if (orchestrationDispatcher.async() && "ready".equals(supervisor.status()) && supervisor.state() != null
                && ("RUNNING".equals(supervisor.state().status()) || "QUEUED".equals(supervisor.state().status()))) {
            return "running";
        }
        return supervisor.status();
    }
}
