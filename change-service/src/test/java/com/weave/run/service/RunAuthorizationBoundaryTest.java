package com.weave.run.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.client.AiOrchestrationClient;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.integration.RunProjectGateway;
import com.weave.run.repository.*;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** 권한 거절 시 업무 쓰기·AI 호출로 넘어가지 않는지 확인한다. DB 없이 실행한다. */
class RunAuthorizationBoundaryTest {
    private final AnalysisRunRepository runs = mock(AnalysisRunRepository.class);
    private final RunResultRepository results = mock(RunResultRepository.class);
    private final RunOperationRepository operations = mock(RunOperationRepository.class);
    private final RunReviewResolutionRepository resolutions = mock(RunReviewResolutionRepository.class);
    private final RunInputRepository inputs = mock(RunInputRepository.class);
    private final ChangeRequestFacade requests = mock(ChangeRequestFacade.class);
    private final RunAuthorizationGateway authorization = mock(RunAuthorizationGateway.class);
    private final AiOrchestrationClient ai = mock(AiOrchestrationClient.class);
    private final UUID actor = UUID.randomUUID();
    private final UUID project = UUID.randomUUID();
    private final UUID requestId = UUID.randomUUID();
    private final BusinessException denied = new BusinessException(GlobalErrorCode.FORBIDDEN);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final RunCoordinationService coordination = mock(RunCoordinationService.class);
    private final com.weave.scope.facade.ScopeFacade scopeFacade = mock(com.weave.scope.facade.ScopeFacade.class);

    private RunStateService stateService() {
        return new RunStateService(runs, results, operations, resolutions, inputs, authorization,
                requests, new InternalRunProperties("test", 1024), mapper, Clock.systemUTC());
    }

    @Test
    void deniedCreationDoesNotReadOrWriteBusinessData() {
        doThrow(denied).when(authorization).assertProjectAccess(actor, project);

        assertThatThrownBy(() -> stateService().create(actor, new CreateRunRequest(project, requestId)))
                .isSameAs(denied);

        verifyNoInteractions(runs, results, operations, resolutions, inputs, requests);
    }

    @Test
    void creationLocksChangeRequestBeforeLookingForExistingRun() {
        when(requests.getCurrentReviewItems(requestId)).thenReturn(
                new com.weave.changerequest.dto.CurrentReviewItems(requestId, project, UUID.randomUUID(), List.of()));
        RuntimeException stop = new RuntimeException("stop after lookup");
        when(runs.findByChangeRequestId(requestId)).thenThrow(stop);

        assertThatThrownBy(() -> stateService().create(actor, new CreateRunRequest(project, requestId)))
                .isSameAs(stop);

        var order = inOrder(requests, runs);
        order.verify(requests).lockForRunCreation(project, requestId);
        order.verify(runs).findByChangeRequestId(requestId);
    }

    @Test
    void readChecksTheStoredProjectRatherThanCallerSuppliedProject() {
        var run = AnalysisRun.create(project, requestId, actor, OffsetDateTime.now());
        when(runs.findSnapshot(run.getRunId())).thenReturn(Optional.of(run));
        doThrow(denied).when(authorization).assertProjectAccess(actor, project);

        assertThatThrownBy(() -> stateService().get(actor, run.getRunId())).isSameAs(denied);

        verify(authorization).assertProjectAccess(actor, project);
        verify(runs).findSnapshot(run.getRunId());
        verifyNoMoreInteractions(runs);
        verifyNoInteractions(results, operations, resolutions, inputs, requests);
    }

    @ParameterizedTest
    @ValueSource(strings = {"start", "status", "step"})
    void deniedOrchestrationDoesNotCallAi(String action) {
        var service = new OrchestrationBridgeService(requests, runs, results, authorization,
                mock(RunProjectGateway.class), mock(RunStateService.class), ai, mapper,
                mock(com.weave.run.dispatch.OrchestrationDispatcher.class), coordination, scopeFacade, com.weave.testing.ReadTransactionTestSupport.manager());
        doThrow(denied).when(authorization).assertCanReadChangeRequest(actor, project);

        assertThatThrownBy(() -> {
            switch (action) {
                case "start" -> service.startOrchestration(project, requestId, actor, null);
                case "status" -> service.getStatus(project, requestId, actor);
                case "step" -> service.step(project, requestId, actor, 0);
                default -> throw new IllegalArgumentException(action);
            }
        }).isSameAs(denied);

        verify(authorization).assertCanReadChangeRequest(actor, project);
        verifyNoInteractions(ai, requests, runs, results);
    }

    @ParameterizedTest
    @ValueSource(strings = {"start", "recalculate", "step"})
    void readPermissionAloneCannotStartAnalysis(String action) {
        var service = new OrchestrationBridgeService(requests, runs, results, authorization,
                mock(RunProjectGateway.class), mock(RunStateService.class), ai, mapper,
                mock(com.weave.run.dispatch.OrchestrationDispatcher.class), coordination, scopeFacade, com.weave.testing.ReadTransactionTestSupport.manager());
        doThrow(denied).when(authorization).assertCanAnalyzeChangeRequest(actor, project);

        assertThatThrownBy(() -> {
            switch (action) {
                case "start" -> service.startOrchestration(project, requestId, actor, null);
                case "recalculate" -> service.recalculateWithRateCard(project, requestId, actor, null);
                case "step" -> service.step(project, requestId, actor, 0);
                default -> throw new IllegalArgumentException(action);
            }
        }).isSameAs(denied);

        verify(authorization).assertCanReadChangeRequest(actor, project);
        verify(authorization).assertCanAnalyzeChangeRequest(actor, project);
        verifyNoInteractions(ai, requests, runs, results);
    }

    @Test
    void readPermissionAloneCannotApproveSupervisorOutput() {
        var service = new OrchestrationBridgeService(requests, runs, results, authorization,
                mock(RunProjectGateway.class), mock(RunStateService.class), ai, mapper,
                mock(com.weave.run.dispatch.OrchestrationDispatcher.class), coordination, scopeFacade, com.weave.testing.ReadTransactionTestSupport.manager());
        var run = AnalysisRun.create(project, requestId, actor, OffsetDateTime.now());
        when(runs.findByChangeRequestId(requestId)).thenReturn(Optional.of(run));
        doThrow(denied).when(authorization).assertCanApprove(actor, project);

        assertThatThrownBy(() -> service.review(project, requestId, actor, null)).isSameAs(denied);

        verify(authorization).assertCanApprove(actor, project);
        verifyNoInteractions(ai, requests, results);
    }
}
