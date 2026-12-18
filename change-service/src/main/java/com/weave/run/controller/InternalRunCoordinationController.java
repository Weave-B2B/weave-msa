package com.weave.run.controller;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.dto.RunCoordinationDtos.AcquireExecutionRequest;
import com.weave.run.dto.RunCoordinationDtos.AnswerQuestionRequest;
import com.weave.run.dto.RunCoordinationDtos.CoordinatedRunView;
import com.weave.run.dto.RunCoordinationDtos.ExecutionReceiptView;
import com.weave.run.dto.RunCoordinationDtos.FencedCommitRequest;
import com.weave.run.dto.RunCoordinationDtos.FinalReviewDecisionRequest;
import com.weave.run.dto.RunCoordinationDtos.FinishUnchangedRequest;
import com.weave.run.dto.RunCoordinationDtos.RequestFinalReviewRequest;
import com.weave.run.dto.RunCoordinationDtos.ReserveLlmAttemptRequest;
import com.weave.run.dto.RunCoordinationDtos.ResumeRunRequest;
import com.weave.run.dto.RunCoordinationDtos.SaveCoordinationRequest;
import com.weave.run.dto.RunCoordinationDtos.WorkerLeaseRequest;
import com.weave.run.dto.RunCoordinationDtos.WorkerLeaseView;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.service.RunCoordinationService;
import com.weave.run.service.RunCoordinationContract;
import com.weave.run.service.RunWorkerLeaseStore;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI Server 전용 Run 조율(Run Coordination) 내부 API.
 * 서비스 토큰(X-Internal-Token)으로 인증하고 실제 사용자는 X-Actor-Member-Id로 전달받는다.
 */
@RestController
@RequestMapping("/internal/v1/runs/{runId}")
public class InternalRunCoordinationController {

    public static final String ACTOR_HEADER = "X-Actor-Member-Id";

    private final RunCoordinationService service;
    private final RunWorkerLeaseStore workerLeases;

    public InternalRunCoordinationController(RunCoordinationService service, RunWorkerLeaseStore workerLeases) {
        this.service = service;
        this.workerLeases = workerLeases;
    }

    @GetMapping("/coordination")
    public ResponseEntity<CoordinatedRunView> getCoordinatedRun(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                                @RequestHeader(value = RunCoordinationContract.HEADER, required = false) String features,
                                                @PathVariable UUID runId) {
        var view = service.getCoordinatedRun(actor(actor), runId);
        String supported = RunCoordinationContract.ANSWER_SUPPLEMENT
                + (RunCoordinationContract.supportsClarification(features) ? "," + RunCoordinationContract.CLARIFICATION_POLICY : "")
                + (RunCoordinationContract.supportsBindings(features) ? "," + RunCoordinationContract.QUESTION_BINDINGS : "");
        return ResponseEntity.ok().header(RunCoordinationContract.HEADER, supported)
                .body(RunCoordinationContract.forFeatures(view, features));
    }

    @PostMapping("/executions/acquire")
    public ExecutionReceiptView acquireExecution(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                                 @PathVariable UUID runId,
                                                 @Valid @RequestBody AcquireExecutionRequest request) {
        return service.acquireExecution(actor(actor), runId, request);
    }

    @PostMapping("/executions/commit")
    public StateChangeReceipt commitExecution(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                              @PathVariable UUID runId,
                                              @Valid @RequestBody FencedCommitRequest request) {
        return service.commitExecution(actor(actor), runId, request);
    }

    @PostMapping("/executions/unchanged")
    public StateChangeReceipt finishUnchanged(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                              @PathVariable UUID runId,
                                              @Valid @RequestBody FinishUnchangedRequest request) {
        return service.finishUnchanged(actor(actor), runId, request);
    }

    @PostMapping("/coordination")
    public StateChangeReceipt saveCoordination(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                               @RequestHeader(value = RunCoordinationContract.HEADER, required = false) String features,
                                               @PathVariable UUID runId,
                                               @Valid @RequestBody SaveCoordinationRequest request) {
        return RunCoordinationContract.supportsSupplement(features)
                ? service.saveCoordination(actor(actor), runId, request)
                : service.saveCoordinationLegacy(actor(actor), runId, request);
    }

    @PostMapping("/question-answers")
    public StateChangeReceipt answerQuestion(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                             @PathVariable UUID runId,
                                             @Valid @RequestBody AnswerQuestionRequest request) {
        return service.answerQuestion(actor(actor), runId, request);
    }

    @PostMapping("/final-review-requests")
    public StateChangeReceipt requestFinalReview(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                                 @PathVariable UUID runId,
                                                 @Valid @RequestBody RequestFinalReviewRequest request) {
        return service.requestFinalReview(actor(actor), runId, request);
    }

    @PostMapping("/final-review-decisions")
    public StateChangeReceipt finalReviewDecision(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                                  @PathVariable UUID runId,
                                                  @Valid @RequestBody FinalReviewDecisionRequest request) {
        return service.finalReviewDecision(actor(actor), runId, request);
    }

    @PostMapping("/llm-attempts")
    public StateChangeReceipt reserveLlmAttempt(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                                @PathVariable UUID runId,
                                                @Valid @RequestBody ReserveLlmAttemptRequest request) {
        return service.reserveLlmAttempt(actor(actor), runId, request);
    }

    @PostMapping("/resume")
    public StateChangeReceipt resumeRun(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                        @PathVariable UUID runId,
                                        @Valid @RequestBody ResumeRunRequest request) {
        return service.resumeRun(actor(actor), runId, request);
    }

    /** Run 단위 작업 점유: 다른 작업이 점유 중이면 acquired=false (워커는 나중에 다시 시도한다) */
    @PostMapping("/worker-lease")
    public WorkerLeaseView acquireWorkerLease(@PathVariable UUID runId, @Valid @RequestBody WorkerLeaseRequest request) {
        return new WorkerLeaseView(workerLeases.acquire(runId, request.holderToken(), request.operationId(), ttl(request)));
    }

    @PostMapping("/worker-lease/renew")
    public WorkerLeaseView renewWorkerLease(@PathVariable UUID runId, @Valid @RequestBody WorkerLeaseRequest request) {
        return new WorkerLeaseView(workerLeases.renew(runId, request.holderToken(), ttl(request)));
    }

    @PostMapping("/worker-lease/release")
    public WorkerLeaseView releaseWorkerLease(@PathVariable UUID runId, @Valid @RequestBody WorkerLeaseRequest request) {
        workerLeases.release(runId, request.holderToken());
        return new WorkerLeaseView(false);
    }

    private static int ttl(WorkerLeaseRequest request) {
        return request.ttlSeconds() == null ? 120 : request.ttlSeconds();
    }

    private UUID actor(String header) {
        try {
            return UUID.fromString(header);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, ACTOR_HEADER + " 헤더가 필요합니다(UUID).");
        }
    }
}
