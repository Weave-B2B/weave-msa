package com.weave.run.service;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.run.client.AiOrchestrationClient;
import com.weave.run.dispatch.OrchestrationDispatcher;
import com.weave.run.dto.RunCoordinationDtos.*;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorViewResponse;
import com.weave.run.entity.*;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.repository.AnalysisRunRepository;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RunContinuationRecoveryTest {
    final RunContinuationStore store = mock(RunContinuationStore.class);
    final AnalysisRunRepository runs = mock(AnalysisRunRepository.class);
    final RunCoordinationService coordination = mock(RunCoordinationService.class);
    final RunAuthorizationGateway authorization = mock(RunAuthorizationGateway.class);
    final AiOrchestrationClient ai = mock(AiOrchestrationClient.class);
    final OrchestrationDispatcher dispatcher = mock(OrchestrationDispatcher.class);
    final Clock clock = Clock.systemUTC();
    final com.weave.changerequest.facade.ChangeRequestFacade changeRequests=mock(com.weave.changerequest.facade.ChangeRequestFacade.class);
    final RunWorkerLeaseStore workerLeases = mock(RunWorkerLeaseStore.class);
    final ObjectMapper mapper = new ObjectMapper();
    final UUID actor=UUID.randomUUID(), project=UUID.randomUUID();
    final AnalysisRun run=AnalysisRun.create(project,UUID.randomUUID(),actor,OffsetDateTime.now(clock));
    final UUID id=run.getRunId();
    final RunContinuationStore.Claim claim=new RunContinuationStore.Claim(id,UUID.randomUUID(),actor,UUID.randomUUID(),1);
    final RunContinuationRecovery recovery=new RunContinuationRecovery(store,runs,coordination,authorization,ai,dispatcher,clock,changeRequests,workerLeases);

    @BeforeEach void setup() {
        when(store.due()).thenReturn(List.of(id));
        when(store.claim(id)).thenReturn(claim);
        when(runs.findSnapshot(id)).thenReturn(Optional.of(run));
        when(dispatcher.async()).thenReturn(true);
    }
    void state(RunStatus status, String hold, boolean open, boolean leased) {
        var node=mapper.createObjectNode();
        if (hold!=null) node.put("hold_reason",hold);
        if (open) node.putArray("questions").addObject().put("status","open").put("blocking",true);
        when(coordination.getCoordinatedRun(actor,id)).thenReturn(new CoordinatedRunView(
            new RunStateView(id,7L,status,Map.of(),null),node,
            leased ? Map.of("agent1",new ExecutionLeaseView("synthetic",OffsetDateTime.now(clock).plusMinutes(10),List.of())) : Map.of(),null));
    }
    SupervisorViewResponse ready(int revision) {
        return new SupervisorViewResponse("ready",null,null,
            new SupervisorViewResponse.RunStateSnapshot(id.toString(),revision,"RUNNING",Map.of()),List.of(),Map.of(),null);
    }

    @Test void dispatchesLatestRevisionAndRetainsIntentAfterAcceptance() {
        state(RunStatus.RUNNING,null,false,false);
        when(ai.getSupervisorView(actor,id.toString())).thenReturn(ready(9),ready(11));
        recovery.recover();
        verify(dispatcher).dispatch(actor,id,9);
        verify(store).defer(claim,30,null);
        verify(store,never()).finish(any());
        // A later idle observation repairs a lost HTTP background task after 202.
        recovery.recover();
        verify(dispatcher).dispatch(actor,id,11);
    }
    @Test void activeLeaseDoesNotDispatchOrConsumeTheIntent() {
        state(RunStatus.RUNNING,null,false,true);
        recovery.recover();
        verifyNoInteractions(ai,dispatcher);
        verify(store).defer(claim,30,null);
        verify(store,never()).finish(any());
    }
    @Test void humanAndTerminalStatesStopRecoveryWithoutChangingThem() {
        for (var status:List.of(RunStatus.WAITING_INPUT,RunStatus.WAITING_PM_REVIEW,RunStatus.COMPLETED,RunStatus.FAILED)) {
            state(status,null,false,false);
            recovery.recover();
        }
        state(RunStatus.RUNNING,"PM hold",false,false); recovery.recover();
        state(RunStatus.RUNNING,null,true,false); recovery.recover();
        verifyNoInteractions(ai,dispatcher);
        verify(store,times(6)).finish(claim);
    }
    @Test void transientLookupFailureBacksOffWithoutAnswerOrResume() {
        state(RunStatus.RUNNING,null,false,false);
        when(ai.getSupervisorView(actor,id.toString())).thenThrow(new IllegalStateException("synthetic"));
        recovery.recover();
        verify(store).defer(claim,30,"IllegalStateException");
        verifyNoInteractions(dispatcher);
        verify(ai,never()).resumeSupervisor(any(),anyString(),any());
        verify(ai,never()).answerSupervisor(any(),anyString(),any());
    }
    @Test void lostDispatchAcknowledgementRetainsIntentAndRetriesTheLatestRevision() {
        state(RunStatus.RUNNING,null,false,false);
        when(ai.getSupervisorView(actor,id.toString())).thenReturn(ready(9),ready(11));
        doThrow(new org.springframework.web.client.ResourceAccessException("synthetic ACK loss"))
                .when(dispatcher).dispatch(actor,id,9);
        recovery.recover();
        verify(store).defer(claim,30,"ResourceAccessException");
        verify(store,never()).finish(any());
        recovery.recover();
        verify(dispatcher).dispatch(actor,id,11);
        verify(store).defer(claim,30,null);
    }
    @Test void runningWorkerJobDefersWithoutDispatchEvenBetweenStages() {
        // 단계 점유가 비어 있어도(확인 게이트 호출 중) 작업 점유가 있으면 다시 보내지 않는다 (중복 실행 방지)
        state(RunStatus.RUNNING, null, false, false);
        when(workerLeases.busy(id)).thenReturn(true);
        recovery.recover();
        verify(store).defer(claim, 30, null);
        verifyNoInteractions(ai, dispatcher);
    }
    @Test void revokedAuthorizationDoesNotDispatch() {
        doThrow(new IllegalStateException("denied")).when(authorization).assertCanAnalyzeChangeRequest(actor,project);
        recovery.recover();
        verifyNoInteractions(ai,dispatcher,coordination);
        verify(store).defer(claim,30,"IllegalStateException");
    }
    @Test void deletedRequestStopsIntentWithoutContactingAI() {
        when(changeRequests.isDeleted(run.getChangeRequestId())).thenReturn(true);
        recovery.recover();
        verify(store).finish(claim);
        verifyNoInteractions(ai,dispatcher,coordination);
    }
    @Test void durableSqsDispatchDefersForGracePeriodAndRetainsIntent() {
        state(RunStatus.RUNNING, null, false, false);
        when(dispatcher.durable()).thenReturn(true);
        when(ai.getSupervisorView(actor, id.toString())).thenReturn(ready(9), ready(11));
        recovery.recover();
        verify(dispatcher).dispatch(actor, id, 9);
        verify(store).defer(claim, 180, null);
        verify(store, never()).finish(any());
        // 유예 시간이 지난 뒤에도 여전히 idle이면 유실된 메시지 복구를 위해 재발행한다.
        var custom = new RunContinuationRecovery(store, runs, coordination, authorization, ai, dispatcher, clock, changeRequests, workerLeases, 240);
        custom.recover();
        verify(dispatcher).dispatch(actor, id, 11);
        verify(store).defer(claim, 240, null);
    }
    @Test void durableSqsDispatchFailureUsesExistingExponentialBackoff() {
        state(RunStatus.RUNNING, null, false, false);
        when(dispatcher.durable()).thenReturn(true);
        when(ai.getSupervisorView(actor, id.toString())).thenReturn(ready(9));
        doThrow(new org.springframework.web.client.ResourceAccessException("sqs down"))
                .when(dispatcher).dispatch(actor, id, 9);
        recovery.recover();
        verify(store).defer(claim, 30, "ResourceAccessException");
        verify(store, never()).defer(claim, 180, null);
    }
    @Test void durableModeWithoutDispatchKeepsShortDeferral() {
        state(RunStatus.RUNNING, null, false, false);
        when(dispatcher.durable()).thenReturn(true);
        when(ai.getSupervisorView(actor, id.toString())).thenReturn(new SupervisorViewResponse(
                "running", null, null,
                new SupervisorViewResponse.RunStateSnapshot(id.toString(), 9, "RUNNING", Map.of()),
                List.of(), Map.of(), null));
        recovery.recover();
        verify(dispatcher, never()).dispatch(any(), any(), anyInt());
        verify(store).defer(claim, 30, null);
    }
    @Test void dispatchersDistinguishDurableSqsAndHttpPaths() {
        var sqs = new com.weave.run.dispatch.SqsOrchestrationDispatcher(null, null);
        var http = new com.weave.run.dispatch.HttpOrchestrationDispatcher(
                true, "http://localhost:8000", "tok", org.springframework.web.client.RestClient.builder());
        org.assertj.core.api.Assertions.assertThat(sqs.durable()).isTrue();
        org.assertj.core.api.Assertions.assertThat(http.durable()).isFalse();
    }
}
