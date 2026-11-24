package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.run.integration.RunAuthorizationGateway;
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

    private ObjectMapper objectMapper;
    private OrchestrationBridgeService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        service = new OrchestrationBridgeService(
                changeRequestFacade, analysisRunRepository, runResultRepository,
                authorizationGateway, projectFacade, runStateService,
                aiOrchestrationClient, objectMapper);
    }

    @Test
    @DisplayName("Supervisor 시작 시 합성 기본값을 쓰지 않고 프로젝트의 현재 유효 단가표 UUID를 전달한다")
    void startUsesCurrentProjectRateCardUuid() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID rateCardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();

        given(changeRequestFacade.getLatestSourceContext(crId)).willReturn(
                new ChangeRequestSourceContext(crId, projectId, "쿠폰 중복", UUID.randomUUID(), "요청 원문", OffsetDateTime.now()));
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(
                new RateCardView(rateCardId, BusinessTime.today())));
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
        assertThat(captor.getValue().rateCardId()).isEqualTo(rateCardId.toString());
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
}
