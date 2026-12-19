package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.dispatch.OrchestrationDispatcher;
import com.weave.global.exception.BusinessException;
import com.weave.global.util.BusinessTime;
import com.weave.run.integration.RunProjectGateway.RateCardView;
import com.weave.run.integration.RunProjectGateway;
import com.weave.run.integration.RunProjectGateway.WorkbookReference;
import com.weave.run.client.AiOrchestrationClient;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.dto.RunDtos.UpdateCalculationContextRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.CreateRunPayload;
import com.weave.run.dto.orchestration.OrchestrationDtos.RecalculateRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorViewResponse;
import com.weave.run.dto.orchestration.OrchestrationDtos.TriggerRequest;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.RunStatus;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunResultRepository;
import com.weave.scope.facade.ScopeFacade;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrchestrationBridgeServiceTest {

    @Mock private ChangeRequestFacade changeRequestFacade;
    @Mock private AnalysisRunRepository analysisRunRepository;
    @Mock private RunResultRepository runResultRepository;
    @Mock private RunAuthorizationGateway authorizationGateway;
    @Mock private RunProjectGateway projectFacade;
    @Mock private RunStateService runStateService;
    @Mock private AiOrchestrationClient aiOrchestrationClient;
    @Mock private RunCoordinationService runCoordinationService;
    @Mock private ScopeFacade scopeFacade;
    private ObjectMapper objectMapper;
    private OrchestrationBridgeService service;
    private RecordingDispatcher dispatcher;

    static final class RecordingDispatcher implements OrchestrationDispatcher {
        boolean async;
        boolean durable;
        RuntimeException failure;
        final List<String> sent = new java.util.ArrayList<>();
        @Override public boolean async() { return async; }
        @Override public boolean durable() { return durable; }
        @Override public void dispatch(UUID actor, UUID runId, int revision) {
            sent.add(actor + ":" + runId + ":" + revision);
            if (failure != null) throw failure;
        }
    }

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        dispatcher = new RecordingDispatcher();
        service = new OrchestrationBridgeService(
                changeRequestFacade, analysisRunRepository, runResultRepository,
                authorizationGateway, projectFacade, runStateService,
                aiOrchestrationClient, objectMapper, dispatcher, runCoordinationService, scopeFacade, com.weave.testing.ReadTransactionTestSupport.manager());
    }

    @Test
    @DisplayName("다른 프로젝트의 Run은 상태와 진행 로그로 조회할 수 없다")
    void statusAndProgressRejectRunFromAnotherProject() {
        UUID authorizedProject = UUID.randomUUID();
        UUID otherProject = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(otherProject, requestId, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(requestId)).willReturn(Optional.of(run));

        assertThatThrownBy(() -> service.getStatus(authorizedProject, requestId, actor))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getProgress(authorizedProject, requestId, actor, 0))
                .isInstanceOf(BusinessException.class);
        verify(aiOrchestrationClient, never()).getSupervisorView(any(), any());
    }

    @Test
    void statusReturnsStoredRequesterAndCreationTimeAcrossViewers() {
        UUID project = UUID.randomUUID();
        UUID cr = UUID.randomUUID();
        UUID invitedMember = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        OffsetDateTime createdAt = OffsetDateTime.parse("2026-12-17T23:30:00Z");
        AnalysisRun run = AnalysisRun.create(project, cr, invitedMember, createdAt);
        UUID runId = run.getRunId();
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(any(), eq(runId.toString())))
                .willReturn(view(runId, "ready", 1, "RUNNING"));
        given(authorizationGateway.findMemberName(invitedMember)).willReturn("테스트 팀원");

        for (UUID viewer : List.of(invitedMember, owner)) {
            var status = service.getStatus(project, cr, viewer);
            assertThat(status.runCreatedAt()).isEqualTo(createdAt);
            assertThat(status.runRequestedBy()).isEqualTo(invitedMember);
            assertThat(status.runRequesterName()).isEqualTo("테스트 팀원");
        }
        verify(authorizationGateway, never()).findMemberName(owner);
    }

    @Test
    @DisplayName("Supervisor 시작 시 합성 기본값을 쓰지 않고 프로젝트의 현재 유효 단가표 UUID와 활성 기준선을 전달한다")
    void startUsesCurrentProjectRateCardUuid() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID rateCardId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();

        given(changeRequestFacade.getLatestSourceContext(crId)).willReturn(
                new ChangeRequestSourceContext(crId, projectId, "쿠폰 중복", UUID.randomUUID(), "요청 원문", OffsetDateTime.now()));
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(
                new RateCardView(rateCardId, BusinessTime.today())));
        given(projectFacade.getCurrentBaselineId(projectId)).willReturn(baselineId);
        given(projectFacade.getBaselineSummary(baselineId)).willReturn(
                new RunProjectGateway.BaselineSummary(baselineId, java.time.LocalDate.of(2026, 11, 1)));
        ObjectNode runNode = objectMapper.createObjectNode();
        runNode.put("run_id", runId.toString());
        runNode.put("state_revision", 0);
        given(aiOrchestrationClient.createRun(eq(actorId), any())).willReturn(runNode);
        given(analysisRunRepository.findById(runId)).willReturn(Optional.empty());
        given(aiOrchestrationClient.executeSupervisor(actorId, runId.toString(), 0)).willReturn(
                new SupervisorViewResponse("ready", null, null,
                        new SupervisorViewResponse.RunStateSnapshot(runId.toString(), 1, "RUNNING", Map.of()),
                        List.of(), Map.of(), null));

        service.startOrchestration(projectId, crId, actorId, new TriggerRequest(null, true));

        ArgumentCaptor<CreateRunPayload> captor = ArgumentCaptor.forClass(CreateRunPayload.class);
        verify(aiOrchestrationClient).createRun(eq(actorId), captor.capture());
        // AI 작업 화면에서 바로 시작해도 최종 승인에 필요한 검토 버전 v1을 먼저 보장한다
        verify(changeRequestFacade).ensureCurrentReviewVersion(projectId, crId, actorId);
        assertThat(captor.getValue().rateCardId()).isEqualTo(rateCardId.toString());
        assertThat(captor.getValue().agent1Input().context().baselineId()).isEqualTo(baselineId.toString());
        assertThat(captor.getValue().agent1Input().context().baselineAsOf()).isEqualTo("2026-11-01");
    }

    @Test
    void startingExistingFailedRunResumesBeforeExecution() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        UUID card = UUID.randomUUID(), baseline = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        run.setRunStatus(RunStatus.FAILED);
        given(changeRequestFacade.getLatestSourceContext(cr)).willReturn(
                new ChangeRequestSourceContext(cr, project, "제목", UUID.randomUUID(), "원문", OffsetDateTime.now()));
        given(projectFacade.findCurrentRateCard(project)).willReturn(Optional.of(new RateCardView(card, BusinessTime.today())));
        given(projectFacade.getCurrentBaselineId(project)).willReturn(baseline);
        given(projectFacade.getBaselineSummary(baseline)).willReturn(new RunProjectGateway.BaselineSummary(baseline, BusinessTime.today()));
        ObjectNode response = objectMapper.createObjectNode().put("run_id", run.getRunId().toString()).put("state_revision", 5);
        given(aiOrchestrationClient.createRun(eq(actor), any())).willReturn(response);
        given(analysisRunRepository.findById(run.getRunId())).willReturn(Optional.of(run));
        given(runStateService.getInputs(actor, run.getRunId())).willReturn(new com.weave.run.dto.RunDtos.RunInputsView(
                run.getRunId(), null, card.toString(), null, null, objectMapper.createObjectNode(), 1));
        given(runCoordinationService.resumeRun(eq(actor), eq(run.getRunId()), any()))
                .willReturn(new StateChangeReceipt(run.getRunId(), "resume", 6, RunStatus.RUNNING, null, null, false));
        given(aiOrchestrationClient.executeSupervisor(actor, run.getRunId().toString(), 6))
                .willReturn(view(run.getRunId(), "ready", 6, "RUNNING"));
        service.startOrchestration(project, cr, actor, new TriggerRequest(null, true));
        verify(aiOrchestrationClient).executeSupervisor(actor, run.getRunId().toString(), 6);
    }

    @Test
    @DisplayName("프로젝트에 활성 기준선이 없으면 Run 생성 전에 중단한다")
    void startFailsWhenNoCurrentBaseline() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        given(changeRequestFacade.getLatestSourceContext(cr)).willReturn(
                new ChangeRequestSourceContext(cr, project, "제목", UUID.randomUUID(), "원문", OffsetDateTime.now()));
        given(projectFacade.findCurrentRateCard(project)).willReturn(Optional.of(
                new RateCardView(UUID.randomUUID(), BusinessTime.today())));
        given(projectFacade.getCurrentBaselineId(project)).willReturn(null);
        assertThatThrownBy(() -> service.startOrchestration(project, cr, actor, new TriggerRequest(null, true)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("활성 기준선");
    }

    @Test
    @DisplayName("AI 재분석: 1차 결과는 두고 영향 산정부터 다시 하도록 상태를 바꾼 뒤 실행을 AI에 맡긴다")
    void reanalyzeMarksImpactForRerunAndDispatches() {
        dispatcher.async = true;
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        UUID runId = run.getRunId();
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(analysisRunRepository.findById(runId)).willReturn(Optional.of(run));
        UUID review = UUID.randomUUID(), item = UUID.randomUUID();
        given(changeRequestFacade.getCurrentReviewItems(cr)).willReturn(
                new com.weave.changerequest.dto.CurrentReviewItems(cr, project, review, List.of(item)));
        given(scopeFacade.getConfirmedJudgments(review)).willReturn(List.of(
                new com.weave.scope.dto.ConfirmedJudgmentView(item, UUID.randomUUID(), UUID.randomUUID(),
                        com.weave.scope.dto.ScopeStatus.IN_SCOPE, "기존 범위", null, OffsetDateTime.now())));
        given(runCoordinationService.reanalyze(eq(actor), eq(runId), eq(run.getStateRevision()), any(),
                eq(Map.of(item, "in_scope")))).willReturn(
                new StateChangeReceipt(runId, "op", 12L, RunStatus.RUNNING, null, null, false));
        given(aiOrchestrationClient.getSupervisorView(actor, runId.toString())).willReturn(view(runId, "ready", 12, "RUNNING"));
        assertThat(service.reanalyze(project, cr, actor).status()).isEqualTo("running");
        assertThat(dispatcher.sent).containsExactly(actor + ":" + runId + ":12");
    }

    @Test
    @DisplayName("상태 조회 시 Agent 1 항목마다 검토 버전 요청 항목 ID(request_item_id)를 붙이고, 짝이 없으면 null로 둔다")
    void statusViewAddsRequestItemIdToAgent1Items() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        UUID runId = run.getRunId(), review = UUID.randomUUID(), requestItem = UUID.randomUUID();
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(analysisRunRepository.findById(runId)).willReturn(Optional.of(run));
        var a1Completed = new SupervisorViewResponse.AgentState("COMPLETED", "res-a1", 1, false);
        given(aiOrchestrationClient.getSupervisorView(actor, runId.toString())).willReturn(
                new SupervisorViewResponse("ready", null, null,
                        new SupervisorViewResponse.RunStateSnapshot(runId.toString(), 1, "RUNNING", Map.of("agent1", a1Completed)),
                        List.of(), Map.of(), null));
        given(runResultRepository.findByRunIdAndResultId(runId, "res-a1")).willReturn(Optional.of(
                com.weave.run.entity.RunResult.of(runId, com.weave.run.entity.AgentType.AGENT1, "res-a1", 1,
                        com.weave.run.entity.ResultExecutionStatus.COMPLETED, List.of(),
                        "{\"meta\":{\"debug\":{\"masking\":{\"status\":\"MASKED\",\"counts\":{\"EMAIL\":2},\"original\":\"hidden\"}}},\"items\":[{\"item_id\":\"CR-1\",\"text\":\"쿠폰 조건 변경\"},{\"item_id\":\"CR-2\",\"text\":\"짝 없는 항목\"}]}",
                        OffsetDateTime.now())));
        given(changeRequestFacade.getCurrentReviewItems(cr)).willReturn(
                new com.weave.changerequest.dto.CurrentReviewItems(cr, project, review, List.of(requestItem)));
        given(runCoordinationService.runItemToReviewItemIds(run, review)).willReturn(Map.of("CR-1", requestItem.toString()));

        var status = service.getStatus(project, cr, actor);
        assertThat(status.agentStates().get("agent1").toString()).contains("MASKED", "EMAIL").doesNotContain("hidden");
        var items = status.items();

        assertThat(items).hasSize(2);
        assertThat(items.get(0)).containsEntry("request_item_id", requestItem.toString());
        assertThat(items.get(1)).containsEntry("request_item_id", null);
    }

    private SupervisorViewResponse view(UUID runId, String status, int revision, String runStatus) {
        return new SupervisorViewResponse(status, null, null,
                new SupervisorViewResponse.RunStateSnapshot(runId.toString(), revision, runStatus, Map.of()),
                List.of(), Map.of(), null);
    }

    @Test
    @DisplayName("비동기 모드: 기존 화면의 단계 실행 요청도 단계를 직접 돌리지 않고 이어 실행을 맡긴다")
    void asyncStepRequestDispatchesInsteadOfSteppingSynchronously() {
        dispatcher.async = true;
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(view(run.getRunId(), "ready", 3, "RUNNING"));
        assertThat(service.step(project, cr, actor, 3).status()).isEqualTo("running");
        assertThat(dispatcher.sent).containsExactly(actor + ":" + run.getRunId() + ":3");
        verify(aiOrchestrationClient, never()).stepSupervisor(any(), any(), any(Integer.class));
    }

    @Test
    @DisplayName("비동기 모드: 답변 뒤 실행 끝을 기다리지 않고 이어 실행을 요청하며 화면에는 실행 중으로 보인다")
    void asyncAnswerDispatchesContinuationAndReturnsRunning() {
        dispatcher.async = true;
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.answerSupervisor(eq(actor), eq(run.getRunId().toString()), any()))
                .willReturn(view(run.getRunId(), "ready", 8, "RUNNING"));
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(view(run.getRunId(), "ready", 8, "RUNNING"));
        assertThat(service.answer(project, cr, actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest(7, "answer-1", "q1", "재사용 가능", "provided")).status())
                .isEqualTo("running");
        assertThat(dispatcher.sent).containsExactly(actor + ":" + run.getRunId() + ":8");
        verify(aiOrchestrationClient, never()).executeSupervisor(any(), any(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("비동기 모드: 다시 이어 실행은 AI가 단계 사이에 있을 때만 요청하고, 사람이 할 일이 남았으면 보내지 않는다")
    void continueRunOnlyDispatchesWhenIdle() {
        dispatcher.async = true;
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(view(run.getRunId(), "waiting_input", 5, "WAITING_INPUT"));
        assertThat(service.continueRun(project, cr, actor).status()).isEqualTo("waiting_input");
        assertThat(dispatcher.sent).isEmpty();
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(view(run.getRunId(), "ready", 6, "RUNNING"));
        assertThat(service.continueRun(project, cr, actor).status()).isEqualTo("running");
        assertThat(dispatcher.sent).containsExactly(actor + ":" + run.getRunId() + ":6");
    }

    @Test
    @DisplayName("프로젝트에 유효한 현재 단가표가 없으면 합성 단가로 대체하지 않고 중단한다")
    void startFailsWhenNoCurrentRateCard() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        given(changeRequestFacade.getLatestSourceContext(crId)).willReturn(
                new ChangeRequestSourceContext(crId, projectId, "쿠폰 중복", UUID.randomUUID(), "요청 원문", OffsetDateTime.now()));
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.startOrchestration(projectId, crId, actorId, new TriggerRequest(null, true)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("유효한 현재 단가표가 없습니다");
    }

    @Test
    @DisplayName("적용일이 미래인 예약 단가표를 명시 지정하면 산정 시작을 차단한다")
    void startRejectsFutureScheduledRateCard() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID futureCardId = UUID.randomUUID();

        given(changeRequestFacade.getLatestSourceContext(crId)).willReturn(
                new ChangeRequestSourceContext(crId, projectId, "쿠폰 중복", UUID.randomUUID(), "요청 원문", OffsetDateTime.now()));
        given(projectFacade.findRateCardById(projectId, futureCardId)).willReturn(Optional.of(
                new RateCardView(futureCardId, BusinessTime.today().plusDays(10))));

        assertThatThrownBy(() -> service.startOrchestration(
                projectId, crId, actorId, new TriggerRequest(futureCardId.toString(), true)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("미래인 예약 단가표");
    }

    @Test
    void recalculateFailedRunResumesBeforeDispatch() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID(), card = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        run.setRunStatus(RunStatus.FAILED);
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(projectFacade.findCurrentRateCard(project)).willReturn(Optional.of(new RateCardView(card, BusinessTime.today())));
        given(runStateService.updateCalculationContext(eq(actor), eq(run.getRunId()), any()))
                .willReturn(new StateChangeReceipt(run.getRunId(), "context", 5, RunStatus.FAILED, null, null, false));
        given(runCoordinationService.resumeRun(eq(actor), eq(run.getRunId()), any()))
                .willReturn(new StateChangeReceipt(run.getRunId(), "resume", 6, RunStatus.RUNNING, null, null, false));
        given(aiOrchestrationClient.executeSupervisor(actor, run.getRunId().toString(), 6))
                .willReturn(new SupervisorViewResponse("ready", null, null,
                        new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(), 6, "RUNNING", Map.of()),
                        List.of(), Map.of(), null));

        service.recalculateWithRateCard(project, cr, actor, new RecalculateRequest(null, "재시도", true));

        var resumed = ArgumentCaptor.forClass(com.weave.run.dto.RunCoordinationDtos.ResumeRunRequest.class);
        verify(runCoordinationService).resumeRun(eq(actor), eq(run.getRunId()), resumed.capture());
        assertThat(resumed.getValue().expectedStateRevision()).isEqualTo(5L);
        verify(aiOrchestrationClient).executeSupervisor(actor, run.getRunId().toString(), 6);
    }

    @Test
    void workbookRecoveryPreservesPinnedRateAndRevision() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        UUID card = UUID.randomUUID(), workbook = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        run.setRunStatus(RunStatus.FAILED);
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(runStateService.getInputs(actor, run.getRunId())).willReturn(
                new com.weave.run.dto.RunDtos.RunInputsView(run.getRunId(), null, card.toString(), null, null));
        given(projectFacade.findRateCardById(project, card)).willReturn(Optional.of(new RateCardView(card, BusinessTime.today())));
        given(projectFacade.findCurrentImpactWorkbook(project)).willReturn(Optional.of(new WorkbookReference(workbook, "a".repeat(64))));
        given(runStateService.updateCalculationContext(eq(actor), eq(run.getRunId()), any()))
                .willReturn(new StateChangeReceipt(run.getRunId(), "context", 5, RunStatus.FAILED, null, null, false));
        given(runCoordinationService.resumeRun(eq(actor), eq(run.getRunId()), any()))
                .willReturn(new StateChangeReceipt(run.getRunId(), "resume", 6, RunStatus.RUNNING, null, null, false));
        given(aiOrchestrationClient.executeSupervisor(actor, run.getRunId().toString(), 6))
                .willReturn(view(run.getRunId(), "ready", 6, "RUNNING"));
        service.recalculateWithRateCard(project, cr, actor, new RecalculateRequest(null, "자료 변경", true, true, 4L));
        var request = ArgumentCaptor.forClass(UpdateCalculationContextRequest.class);
        verify(runStateService).updateCalculationContext(eq(actor), eq(run.getRunId()), request.capture());
        assertThat(request.getValue().rateCardId()).isEqualTo(card.toString());
        assertThat(request.getValue().workbookDocumentVersionId()).isEqualTo(workbook);
        assertThat(request.getValue().expectedStateRevision()).isEqualTo(4L);
        verify(projectFacade, never()).findCurrentRateCard(project);
    }

    @Test
    void workbookRecoveryRequiresAnApprovedWorkbook() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID(), card = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(runStateService.getInputs(actor, run.getRunId())).willReturn(
                new com.weave.run.dto.RunDtos.RunInputsView(run.getRunId(), null, card.toString(), null, null));
        given(projectFacade.findRateCardById(project, card)).willReturn(Optional.of(new RateCardView(card, BusinessTime.today())));
        assertThatThrownBy(() -> service.recalculateWithRateCard(project, cr, actor,
                new RecalculateRequest(null, "자료 변경", true, true, 4L))).hasMessageContaining("승인된 일정·공수 자료가 없습니다");
        verify(runStateService, never()).updateCalculationContext(any(), any(), any());
    }

    @Test
    void recalculateDoesNotDispatchWhenResumeIsBlocked() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID(), card = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        run.setRunStatus(RunStatus.FAILED);
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(projectFacade.findCurrentRateCard(project)).willReturn(Optional.of(new RateCardView(card, BusinessTime.today())));
        given(runStateService.updateCalculationContext(eq(actor), eq(run.getRunId()), any()))
                .willReturn(new StateChangeReceipt(run.getRunId(), "context", 5, RunStatus.FAILED, null, null, false));
        given(runCoordinationService.resumeRun(eq(actor), eq(run.getRunId()), any()))
                .willThrow(new IllegalStateException("미해결 질문 또는 실행 상태"));

        assertThatThrownBy(() -> service.recalculateWithRateCard(project, cr, actor,
                new RecalculateRequest(null, "재시도", true))).hasMessageContaining("미해결 질문");
        verify(aiOrchestrationClient, never()).executeSupervisor(any(), any(), org.mockito.ArgumentMatchers.anyInt());
        assertThat(dispatcher.sent).isEmpty();
    }

    @Test
    void failedMissingWorkbookHasSafeUserMessage() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(new SupervisorViewResponse("error", null, null,
                        new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(), 5, "FAILED", Map.of()),
                        List.of(), Map.of(), null));
        var failure = com.weave.run.entity.RunResult.of(run.getRunId(), com.weave.run.entity.AgentType.AGENT3,
                "failed", 1, com.weave.run.entity.ResultExecutionStatus.FAILED, List.of(),
                "{\"error\":{\"code\":\"IMPACT_WORKBOOK_MISSING\"}}", OffsetDateTime.now());
        given(runResultRepository.findFirstByRunIdAndExecutionStatusOrderByCreatedAtDesc(run.getRunId(),
                com.weave.run.entity.ResultExecutionStatus.FAILED)).willReturn(Optional.of(failure));
        assertThat(service.getStatus(project, cr, actor).reason()).contains("원본", "복구", "다시 시도");
    }

    @Test
    void heldAttemptPreservesPreviousResultPointer() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(new SupervisorViewResponse("error", null, null,
                        new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(), 5, "FAILED", Map.of("agent3", new SupervisorViewResponse.AgentState("FAILED", "prior", 1, false))),
                        List.of(), Map.of(), null));
        var failure = com.weave.run.entity.RunResult.of(run.getRunId(), com.weave.run.entity.AgentType.AGENT3,
                "failed", 1, com.weave.run.entity.ResultExecutionStatus.FAILED, List.of(),
                "{\"meta\":{\"debug\":{\"masking\":{\"status\":\"HELD\"}}},\"error\":{\"code\":\"UPSTREAM_NOT_READY\"}}", OffsetDateTime.now());
        given(runResultRepository.findFirstByRunIdAndExecutionStatusOrderByCreatedAtDesc(run.getRunId(),
                com.weave.run.entity.ResultExecutionStatus.FAILED)).willReturn(Optional.of(failure));
        assertThat(service.getStatus(project, cr, actor).agentStates().get("agent3").toString()).contains("HELD", "prior");
    }

    @Test
    void failedChangedWorkbookReturnsActionableFailureCode() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(view(run.getRunId(), "error", 5, "FAILED"));
        var failure = com.weave.run.entity.RunResult.of(run.getRunId(), com.weave.run.entity.AgentType.AGENT3,
                "failed", 1, com.weave.run.entity.ResultExecutionStatus.FAILED, List.of(),
                "{\"error\":{\"code\":\"IMPACT_WORKBOOK_CHANGED\"}}", OffsetDateTime.now());
        given(runResultRepository.findFirstByRunIdAndExecutionStatusOrderByCreatedAtDesc(run.getRunId(),
                com.weave.run.entity.ResultExecutionStatus.FAILED)).willReturn(Optional.of(failure));
        var result = service.getStatus(project, cr, actor);
        assertThat(result.failureCode()).isEqualTo("IMPACT_WORKBOOK_CHANGED");
        assertThat(result.reason()).contains("변경", "재산정");
    }

    @Test
    @DisplayName("새 단가표로 재산정 요청 시 계산 컨텍스트 리비전을 갱신하고 Supervisor를 재개한다")
    void recalculateUpdatesCalculationContextAndResumesSupervisor() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID newRateCardId = UUID.randomUUID();
        UUID workbookVersionId = UUID.randomUUID();

        AnalysisRun run = AnalysisRun.create(projectId, crId, actorId, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(crId)).willReturn(Optional.of(run));
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(
                new RateCardView(newRateCardId, BusinessTime.today())));
        given(projectFacade.findCurrentImpactWorkbook(projectId)).willReturn(Optional.of(
                new WorkbookReference(workbookVersionId,"a".repeat(64))));
        // 실제 Spring 트랜잭션 경계에서 확인한다. AI callback은 커밋된 리비전을 읽어야 한다.
        var dataSource = org.mockito.Mockito.mock(javax.sql.DataSource.class);
        given(dataSource.getConnection()).willAnswer(invocation -> {
            var connection = org.mockito.Mockito.mock(java.sql.Connection.class);
            given(connection.getAutoCommit()).willReturn(true);
            return connection;
        });
        var manager = new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource);
        var tx = new org.springframework.transaction.support.TransactionTemplate(manager);
        var committed = new java.util.concurrent.atomic.AtomicBoolean();
        given(runStateService.updateCalculationContext(eq(actorId), eq(run.getRunId()), any()))
                .willAnswer(invocation -> {
                    tx.execute(status -> {
                        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                                new org.springframework.transaction.support.TransactionSynchronization() {
                                    @Override public void afterCommit() { committed.set(true); }
                                });
                        return null;
                    });
                    return new StateChangeReceipt(run.getRunId(), "op-1", 5L, RunStatus.RUNNING, null, null, false);
                });
        given(aiOrchestrationClient.executeSupervisor(actorId, run.getRunId().toString(), 5)).willAnswer(invocation -> {
            assertThat(committed).isTrue();
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new SupervisorViewResponse("waiting_final_review", null, null,
                    new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(), 7, "WAITING_PM_REVIEW", Map.of()),
                    List.of(), Map.of(), null);
        });
        var factory = new org.springframework.aop.framework.ProxyFactory(service);
        factory.addAdvice(new org.springframework.transaction.interceptor.TransactionInterceptor(manager,
                new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource()));
        var proxy = (OrchestrationBridgeService) factory.getProxy();
        var view = tx.execute(status -> proxy.recalculateWithRateCard(projectId, crId, actorId,
                new RecalculateRequest(null, "BE 단가 인상 반영", true)));

        assertThat(view.stateRevision()).isEqualTo(7);
        ArgumentCaptor<UpdateCalculationContextRequest> captor =
                ArgumentCaptor.forClass(UpdateCalculationContextRequest.class);
        verify(runStateService).updateCalculationContext(eq(actorId), eq(run.getRunId()), captor.capture());
        assertThat(captor.getValue().rateCardId()).isEqualTo(newRateCardId.toString());
        assertThat(captor.getValue().workbookDocumentVersionId()).isEqualTo(workbookVersionId);
    }

    @Test
    void genericInputsCannotBypassCalculationContextValidation() {
        assertThatThrownBy(() -> objectMapper.readValue("""
                {"kind":"CALCULATION_CONTEXT","payload":{"rate_card_id":"foreign-project"}}
                """, com.weave.run.dto.RunDtos.SubmitInputRequest.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void answeringAQuestionAutomaticallyContinuesFromTheReturnedRevision() {
        var project = UUID.randomUUID(); var cr = UUID.randomUUID(); var actor = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.answerSupervisor(eq(actor), eq(run.getRunId().toString()), any()))
                .willReturn(new SupervisorViewResponse("ready", null, null,
                        new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(), 8, "RUNNING", Map.of()),
                        List.of(), Map.of(), null));
        given(aiOrchestrationClient.executeSupervisor(actor, run.getRunId().toString(), 8))
                .willReturn(new SupervisorViewResponse("waiting_final_review", null, null,
                        new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(), 10, "WAITING_PM_REVIEW", Map.of()),
                        List.of(), Map.of(), null));
        var response = service.answer(project, cr, actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest(7,"answer-1","q1","재사용 가능","provided"));
        assertThat(response.status()).isEqualTo("waiting_final_review");
        assertThat(response.stateRevision()).isEqualTo(10);
    }

    @Test
    void finalReviewUsesCurrentServerBundleAndRejectsOutdatedRevision() {
        var project = UUID.randomUUID(); var cr = UUID.randomUUID(); var actor = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        var bundle = objectMapper.createObjectNode().put("document_fingerprint", "latest-document");
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(actor,run.getRunId().toString()))
                .willReturn(new SupervisorViewResponse("waiting_final_review",null,null,
                        new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(),10,"WAITING_PM_REVIEW",Map.of()),
                        List.of(),Map.of(),bundle));
        assertThatThrownBy(() -> service.review(project,cr,actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.ReviewRequest(9,"review-old","approve")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("검토 대상이 변경");
        given(aiOrchestrationClient.reviewSupervisor(eq(actor),eq(run.getRunId().toString()),any()))
                .willReturn(new SupervisorViewResponse("completed",null,null,
                        new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(),11,"COMPLETED",Map.of()),
                        List.of(),Map.of(),null));
        service.review(project,cr,actor,new com.weave.run.dto.orchestration.OrchestrationDtos.ReviewRequest(10,"review-1","approve"));
        var captor = ArgumentCaptor.forClass(com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorReviewPayload.class);
        verify(aiOrchestrationClient).reviewSupervisor(eq(actor),eq(run.getRunId().toString()),captor.capture());
        assertThat(captor.getValue().bundle()).isEqualTo(bundle);
    }

    @Test
    void supplementRequiresTheSameRunAndReplayDoesNotDispatchAgain() {
        var project = UUID.randomUUID(); var cr = UUID.randomUUID(); var actor = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        assertThatThrownBy(() -> service.answer(project, cr, actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest(7, "supplement", "q", "API", "provided", UUID.randomUUID(), true)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.answer(project, cr, actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest(7, "supplement", "q", "API", "provided", null, true)))
                .isInstanceOf(BusinessException.class);
        dispatcher.async = true;
        var state = new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(), 8, "RUNNING", Map.of());
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(new SupervisorViewResponse("ready", null, null, state, List.of(), Map.of(), null));
        given(aiOrchestrationClient.answerSupervisor(eq(actor), eq(run.getRunId().toString()), any()))
                .willReturn(new SupervisorViewResponse("ready", null, null, state, List.of(), Map.of(), null, List.of(), false))
                .willReturn(new SupervisorViewResponse("ready", null, null, state, List.of(), Map.of(), null, List.of(), true));
        var request = new com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest(7, "supplement", "q", "API", "provided", run.getRunId(), true);
        service.answer(project, cr, actor, request);
        service.answer(project, cr, actor, request);
        assertThat(dispatcher.sent).hasSize(1);
        var payload = ArgumentCaptor.forClass(com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorAnswerPayload.class);
        verify(aiOrchestrationClient, org.mockito.Mockito.times(2)).answerSupervisor(eq(actor), eq(run.getRunId().toString()), payload.capture());
        assertThat(payload.getValue().supplement()).isTrue();
    }
    @Test
    void savedAnswerWithFailedDispatchRecoversOnlyFromTheLatestIdleState() {
        var project = UUID.randomUUID(); var cr = UUID.randomUUID(); var actor = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        dispatcher.async = true;
        dispatcher.failure = new IllegalStateException("dispatch acknowledgement lost");
        var saved = new SupervisorViewResponse.RunStateSnapshot(run.getRunId().toString(), 8, "RUNNING", Map.of());
        given(aiOrchestrationClient.answerSupervisor(eq(actor), eq(run.getRunId().toString()), any()))
                .willReturn(new SupervisorViewResponse("ready", null, null, saved, List.of(), Map.of(), null, List.of(), false))
                .willReturn(new SupervisorViewResponse("ready", null, null, saved, List.of(), Map.of(), null, List.of(), true));
        var request = new com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest(7, "same-answer", "q", "API", "provided");
        assertThatThrownBy(() -> service.answer(project, cr, actor, request))
                .isInstanceOf(IllegalStateException.class);
        // Replaying the stored receipt must not dispatch from its old revision.
        assertThat(service.answer(project, cr, actor, request).stateRevision()).isEqualTo(8);
        assertThat(dispatcher.sent).containsExactly(actor + ":" + run.getRunId() + ":8");
        dispatcher.failure = null;
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(view(run.getRunId(), "ready", 9, "RUNNING"))
                .willReturn(view(run.getRunId(), "running", 10, "RUNNING"));
        assertThat(service.continueRun(project, cr, actor).stateRevision()).isEqualTo(10);
        assertThat(dispatcher.sent).containsExactly(actor + ":" + run.getRunId() + ":8", actor + ":" + run.getRunId() + ":9");
    }

    @Test
    @DisplayName("conditionalItemIds 재분석 호출은 조건부 ID를 넘기고 buildOrchestrationView에 resultStatus와 conditional_item_ids를 노출한다")
    void reanalyzeWithConditionalItemIdsDispatchesAndExposesResultStatus() {
        dispatcher.async = true;
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        AnalysisRun run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        UUID runId = run.getRunId();
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(analysisRunRepository.findById(runId)).willReturn(Optional.of(run));
        given(changeRequestFacade.getCurrentReviewItems(cr)).willReturn(null);
        given(runCoordinationService.reanalyze(eq(actor), eq(runId), eq(run.getStateRevision()), any(),
                eq(Map.of()), eq(List.of("CR-1-1")))).willReturn(
                new StateChangeReceipt(runId, "op", 9L, RunStatus.RUNNING, null, null, false));
        var a3Completed = new SupervisorViewResponse.AgentState("COMPLETED", "res-a3", 9, false);
        given(aiOrchestrationClient.getSupervisorView(actor, runId.toString())).willReturn(
                new SupervisorViewResponse("waiting_final_review", null, null,
                        new SupervisorViewResponse.RunStateSnapshot(runId.toString(), 9, "WAITING_PM_REVIEW", Map.of("agent3", a3Completed)),
                        List.of(), Map.of(), null));
        given(runResultRepository.findByRunIdAndResultId(runId, "res-a3")).willReturn(Optional.of(
                com.weave.run.entity.RunResult.of(runId, com.weave.run.entity.AgentType.AGENT3, "res-a3", 9,
                        com.weave.run.entity.ResultExecutionStatus.COMPLETED, List.of(),
                        "{\"status\":\"NOT_REQUIRED\",\"estimates\":[],\"source\":{\"conditional_item_ids\":[\"CR-1-1\"]}}",
                        OffsetDateTime.now())));

        var view = service.reanalyze(project, cr, actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.ReanalyzeRequest(List.of("CR-1-1")));

        assertThat(dispatcher.sent).containsExactly(actor + ":" + runId + ":9");
        assertThat(view.estimateSummary()).containsEntry("resultStatus", "NOT_REQUIRED");
        assertThat(view.estimateSummary().get("conditional_item_ids")).isEqualTo(List.of("CR-1-1"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    @DisplayName("상태 조회·답변 응답이 읽기 트랜잭션에서 항목·요청 항목 ID·범위·견적을 유지한다")
    void preservesCommittedResultsInReadTransaction(boolean answer) {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        var itemId = UUID.randomUUID();
        given(analysisRunRepository.findByChangeRequestId(cr)).willAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            return Optional.of(run);
        });
        given(analysisRunRepository.findById(run.getRunId())).willReturn(Optional.of(run));
        given(changeRequestFacade.getCurrentReviewItems(cr)).willReturn(
                new com.weave.changerequest.dto.CurrentReviewItems(cr, project, UUID.randomUUID(), List.of()));
        given(runCoordinationService.runItemToReviewItemIds(eq(run), any())).willAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            return Map.of("CR-1", itemId.toString());
        });
        var agents = Map.of("agent1", new SupervisorViewResponse.AgentState("COMPLETED", "a1", 1, false),
                "agent2", new SupervisorViewResponse.AgentState("COMPLETED", "a2", 2, false),
                "agent3", new SupervisorViewResponse.AgentState("COMPLETED", "a3", 3, false));
        var supervisor = new SupervisorViewResponse("completed", "done", "완료", new SupervisorViewResponse.RunStateSnapshot(
                run.getRunId().toString(), 3, "COMPLETED", agents), List.of(), Map.of(), null);
        if (answer) {
            given(aiOrchestrationClient.answerSupervisor(eq(actor), eq(run.getRunId().toString()), any())).willAnswer(call -> {
                assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                return supervisor;
            });
        } else {
            given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString())).willAnswer(call -> {
                assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                return supervisor;
            });
        }
        var payloads = Map.of("a1", "{\"items\":[{\"item_id\":\"CR-1\",\"text\":\"검색\"}]}",
                "a2", "{\"label\":\"IN_SCOPE\"}", "a3", "{\"totals\":{\"md\":2}}");
        payloads.forEach((id, payload) -> given(runResultRepository.findByRunIdAndResultId(run.getRunId(), id))
                .willAnswer(call -> {
                    assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                    assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
                    return Optional.of(com.weave.run.entity.RunResult.of(run.getRunId(),
                            com.weave.run.entity.AgentType.valueOf("AGENT" + id.substring(1)), id, 1,
                            com.weave.run.entity.ResultExecutionStatus.COMPLETED, List.of(), payload, OffsetDateTime.now()));
                }));
        var result = answer ? service.answer(project, cr, actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest(3, "answer-1", "q1", "검색 허용", "provided"))
                : service.getStatus(project, cr, actor);
        assertThat(result.items()).containsExactly(Map.of("item_id", "CR-1", "text", "검색", "request_item_id", itemId.toString()));
        assertThat(result.latestScopeAnalysis()).containsExactlyEntriesOf(Map.of("label", "IN_SCOPE"));
        assertThat(result.estimateSummary()).containsExactlyEntriesOf(Map.of("md", 2));
        assertThat(result.runId()).isEqualTo(run.getRunId());
        assertThat(result.status()).isEqualTo("completed");
        assertThat(result.stateRevision()).isEqualTo(3);
        var order = org.mockito.Mockito.inOrder(authorizationGateway, analysisRunRepository, aiOrchestrationClient, runResultRepository);
        order.verify(authorizationGateway).assertCanReadChangeRequest(actor, project);
        order.verify(analysisRunRepository).findByChangeRequestId(cr);
        if (answer) {
            order.verify(aiOrchestrationClient).answerSupervisor(eq(actor), eq(run.getRunId().toString()), any());
        } else {
            order.verify(aiOrchestrationClient).getSupervisorView(actor, run.getRunId().toString());
        }
        order.verify(runResultRepository).findByRunIdAndResultId(run.getRunId(), "a1");
    }

    @Test
    void ordinaryStatusNeverIncludesFailedResultDiagnostics() throws Exception {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString())).willReturn(
                new SupervisorViewResponse("error", null, "실패", new SupervisorViewResponse.RunStateSnapshot(
                        run.getRunId().toString(), 5, "FAILED", Map.of("agent2",
                        new SupervisorViewResponse.AgentState("FAILED", "failure", 1, false))), List.of(), Map.of(), null));
        var failure = com.weave.run.entity.RunResult.of(run.getRunId(), com.weave.run.entity.AgentType.AGENT2,
                "failure", 1, com.weave.run.entity.ResultExecutionStatus.FAILED, List.of(),
                "{\"error\":{\"code\":\"TOOL_EXECUTION_FAILED\",\"diagnostic\":{\"message\":\"PRIVATE\"}}}", OffsetDateTime.now());
        given(runResultRepository.findByRunIdAndResultId(run.getRunId(), "failure")).willReturn(Optional.of(failure));
        given(runResultRepository.findFirstByRunIdAndExecutionStatusOrderByCreatedAtDesc(run.getRunId(),
                com.weave.run.entity.ResultExecutionStatus.FAILED)).willReturn(Optional.of(failure));
        var result = service.getStatus(project, cr, actor);
        assertThat(result.latestScopeAnalysis()).isEmpty();
        assertThat(objectMapper.writeValueAsString(result)).doesNotContain("diagnostic", "PRIVATE");
    }

    @Test
    @DisplayName("상태 조회의 권한 확인과 AI 호출은 트랜잭션 밖이다")
    void statusCallsGatewaysOutsideTransaction() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        org.mockito.Mockito.doAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return null;
        }).when(authorizationGateway).assertCanReadChangeRequest(actor, project);
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString())).willAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return view(run.getRunId(), "ready", 0, "QUEUED");
        });
        var manager = com.weave.testing.ReadTransactionTestSupport.manager();
        com.weave.testing.ReadTransactionTestSupport.proxy(service, manager).getStatus(project, cr, actor);
    }

    @Test
    @DisplayName("SQS 발행 성공 시에만 유예 시간을 기록하고 실패나 HTTP 경로에서는 기록하지 않는다")
    void marksContinuationDispatchedOnlyOnSuccessfulDurableDispatch() {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID();
        UUID generation = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString()))
                .willReturn(view(run.getRunId(), "ready", 3, "RUNNING"));
        given(runCoordinationService.ensureContinuation(actor, run.getRunId())).willReturn(generation);

        dispatcher.async = true;
        dispatcher.durable = true;
        service.continueRun(project, cr, actor);
        verify(runCoordinationService).markContinuationDispatched(run.getRunId(), generation, 180);

        dispatcher.durable = false;
        service.continueRun(project, cr, actor);
        verify(runCoordinationService, org.mockito.Mockito.times(1))
                .markContinuationDispatched(any(), any(), org.mockito.ArgumentMatchers.anyInt());

        dispatcher.durable = true;
        dispatcher.failure = new RuntimeException("sqs publish failed");
        assertThatThrownBy(() -> service.continueRun(project, cr, actor))
                .hasMessage("sqs publish failed");
        verify(runCoordinationService, org.mockito.Mockito.times(1))
                .markContinuationDispatched(any(), any(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("상업 조건 변경 후 RunResult와 동일한 인건비 기반이면 최신 계산 스냅샷을 estimateSummary.pricing에 반영한다")
    void overlaysLatestCommercialPricingWithoutModifyingRunResult() throws Exception {
        UUID project = UUID.randomUUID(), cr = UUID.randomUUID(), actor = UUID.randomUUID(), reviewId = UUID.randomUUID();
        var run = AnalysisRun.create(project, cr, actor, OffsetDateTime.now());
        var estimateFacade = org.mockito.Mockito.mock(com.weave.estimate.facade.EstimateFacade.class);
        var field = OrchestrationBridgeService.class.getDeclaredField("estimateFacade");
        field.setAccessible(true);
        field.set(service, estimateFacade);

        given(analysisRunRepository.findByChangeRequestId(cr)).willReturn(Optional.of(run));
        given(analysisRunRepository.findById(run.getRunId())).willReturn(Optional.of(run));
        given(changeRequestFacade.getCurrentReviewItems(cr))
                .willReturn(new com.weave.changerequest.dto.CurrentReviewItems(cr, project, reviewId, List.of()));
        var supervisorView = new SupervisorViewResponse(
                "waiting_final_review", null, null,
                new SupervisorViewResponse.RunStateSnapshot(
                        run.getRunId().toString(), 4, "WAITING_PM_REVIEW",
                        Map.of("agent3", new SupervisorViewResponse.AgentState("COMPLETED", "a3-res", 1, false))),
                List.of(), Map.of("agreement", Map.of("body", "초안")), null);
        given(aiOrchestrationClient.getSupervisorView(actor, run.getRunId().toString())).willReturn(supervisorView);

        ObjectNode a3Payload = objectMapper.createObjectNode();
        a3Payload.putObject("pricing").put("input_hash", "old-hash").put("supply_amount", 1000000);
        given(runResultRepository.findByRunIdAndResultId(run.getRunId(), "a3-res"))
                .willReturn(Optional.of(com.weave.run.entity.RunResult.of(
                        run.getRunId(), com.weave.run.entity.AgentType.AGENT3, "a3-res", 1,
                        com.weave.run.entity.ResultExecutionStatus.COMPLETED, List.of(),
                        objectMapper.writeValueAsString(a3Payload), OffsetDateTime.now())));

        ObjectNode latestPricing = objectMapper.createObjectNode();
        latestPricing.put("input_hash", "new-vat-hash").put("supply_amount", 909091);
        var summary = new com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse(
                BigDecimal.ONE, Map.of(), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO, "KRW", List.of(),
                BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(909091), BigDecimal.valueOf(90909),
                BigDecimal.valueOf(1000000), null, null, latestPricing, null);
        given(estimateFacade.getEstimateSummary(reviewId, null)).willReturn(summary);
        given(estimateFacade.hasSameLaborBase(any(), any())).willReturn(true);

        var result = service.getStatus(project, cr, actor);

        assertThat(result.status()).isEqualTo("waiting_final_review");
        @SuppressWarnings("unchecked")
        Map<String, Object> pricingMap = (Map<String, Object>) result.estimateSummary().get("pricing");
        assertThat(pricingMap.get("input_hash")).isEqualTo("new-vat-hash");
    }

}
