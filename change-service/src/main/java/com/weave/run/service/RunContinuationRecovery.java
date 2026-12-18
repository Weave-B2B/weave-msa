package com.weave.run.service;

import com.weave.run.client.AiOrchestrationClient;
import com.weave.run.dispatch.OrchestrationDispatcher;
import com.weave.run.entity.RunStatus;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.changerequest.facade.ChangeRequestFacade;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Recovers only explicitly persisted execution intent; never scans arbitrary RUNNING runs. */
@Component
@Slf4j
@ConditionalOnProperty(prefix="app.ai", name="continuation-recovery-enabled", havingValue="true", matchIfMissing=true)
public class RunContinuationRecovery {
    private final RunContinuationStore store;
    private final AnalysisRunRepository runs;
    private final RunCoordinationService coordination;
    private final RunAuthorizationGateway authorization;
    private final AiOrchestrationClient ai;
    private final OrchestrationDispatcher dispatcher;
    private final Clock clock;
    private final ChangeRequestFacade changeRequests;
    private final RunWorkerLeaseStore workerLeases;
    private final int dispatchGraceSeconds;

    @Autowired
    public RunContinuationRecovery(
            RunContinuationStore store,
            AnalysisRunRepository runs,
            RunCoordinationService coordination,
            RunAuthorizationGateway authorization,
            AiOrchestrationClient ai,
            OrchestrationDispatcher dispatcher,
            Clock clock,
            ChangeRequestFacade changeRequests,
            RunWorkerLeaseStore workerLeases,
            @Value("${app.ai.continuation-dispatch-grace-seconds:180}") int dispatchGraceSeconds) {
        this.store = store;
        this.runs = runs;
        this.coordination = coordination;
        this.authorization = authorization;
        this.ai = ai;
        this.dispatcher = dispatcher;
        this.clock = clock;
        this.changeRequests = changeRequests;
        this.workerLeases = workerLeases;
        this.dispatchGraceSeconds = dispatchGraceSeconds;
    }

    public RunContinuationRecovery(
            RunContinuationStore store,
            AnalysisRunRepository runs,
            RunCoordinationService coordination,
            RunAuthorizationGateway authorization,
            AiOrchestrationClient ai,
            OrchestrationDispatcher dispatcher,
            Clock clock,
            ChangeRequestFacade changeRequests,
            RunWorkerLeaseStore workerLeases) {
        this(store, runs, coordination, authorization, ai, dispatcher, clock, changeRequests, workerLeases, 180);
    }

    @Scheduled(fixedDelayString="${app.ai.continuation-recovery-ms:10000}", initialDelayString="${app.ai.continuation-recovery-ms:10000}")
    public void recover() {
        for (UUID runId : store.due()) {
            var claim = store.claim(runId);
            if (claim == null) continue;
            try {
                recover(claim);
            } catch (RuntimeException failure) {
                String code = failure.getClass().getSimpleName();
                store.defer(claim, Math.min(300, 15 * (1 << Math.min(claim.attempts(), 4))), code);
                log.warn("오케스트레이션 복구 재시도: runId={}, attempt={}, error={}", runId, claim.attempts(), code);
            }
        }
    }

    private void recover(RunContinuationStore.Claim claim) {
        var run = runs.findSnapshot(claim.runId()).orElse(null);
        if (run == null) { store.finish(claim); return; }
        authorization.assertCanAnalyzeChangeRequest(claim.actor(), run.getProjectId());
        if (changeRequests.isDeleted(run.getChangeRequestId())) { store.finish(claim); return; }
        var current = coordination.getCoordinatedRun(claim.actor(), claim.runId());
        var status = current.state().status();
        boolean openQuestion = false;
        for (var q : current.coordination().path("questions")) {
            if (q.path("blocking").asBoolean(true) && "open".equals(q.path("status").asText())) openQuestion = true;
        }
        if ((status != RunStatus.RUNNING && status != RunStatus.QUEUED) || openQuestion
                || !current.coordination().path("hold_reason").asText("").isBlank()) {
            store.finish(claim); return;
        }
        var now = OffsetDateTime.now(clock);
        // 단계 점유는 단계 사이(확인 게이트 등)에 비므로, 작업 점유로 실행 중인 작업이 있는지 함께 본다 (중복 실행 방지)
        if (workerLeases.busy(claim.runId())
                || current.executions().values().stream().anyMatch(lease -> lease.expiresAt().isAfter(now))) {
            store.defer(claim, 30, null); return;
        }
        var view = ai.getSupervisorView(claim.actor(), claim.runId().toString());
        if (Set.of("waiting", "waiting_input", "waiting_final_review", "completed", "error").contains(view.status())) {
            store.finish(claim); return;
        }
        boolean dispatchedDurable = false;
        if ("ready".equals(view.status()) && view.state() != null
                && claim.runId().toString().equals(view.state().runId())
                && Set.of("RUNNING", "QUEUED").contains(view.state().status())) {
            if (dispatcher.async()) {
                dispatcher.dispatch(claim.actor(), claim.runId(), view.state().stateRevision());
                dispatchedDurable = dispatcher.durable();
            } else {
                ai.executeSupervisor(claim.actor(), claim.runId().toString(), view.state().stateRevision());
            }
            log.info("오케스트레이션 복구 요청: runId={}, revision={}, attempt={}", claim.runId(), view.state().stateRevision(), claim.attempts());
        }
        // Acceptance (including HTTP 202) isn't completion. Retain until a real stop or terminal state.
        int deferSeconds = (dispatchedDurable && dispatchGraceSeconds > 0) ? dispatchGraceSeconds : 30;
        store.defer(claim, deferSeconds, null);
    }
}
