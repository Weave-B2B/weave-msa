package com.weave.run.controller;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.dto.RunDtos.CommitResultRequest;
import com.weave.run.dto.RunDtos.CommittedResultView;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.RecordEditRequest;
import com.weave.run.dto.RunDtos.RequestReviewRequest;
import com.weave.run.dto.RunDtos.ResolveReviewRequest;
import com.weave.run.dto.RunDtos.RunInputsView;
import com.weave.run.dto.RunDtos.SubmitInputRequest;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.dto.RunDtos.StartAgentRequest;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.dto.RunDtos.UpdateCalculationContextRequest;
import com.weave.run.dto.RunProgressDtos.AppendProgressReceipt;
import com.weave.run.dto.RunProgressDtos.AppendProgressRequest;
import com.weave.run.service.RunProgressService;
import com.weave.run.service.RunStateService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** AI Server 전용 내부 API. 서비스 토큰(X-Internal-Token)으로 인증하고 실제 사용자는 X-Actor-Member-Id로 전달받는다. */
@RestController
@RequestMapping("/internal/v1/runs")
public class InternalRunController {

    public static final String ACTOR_HEADER = "X-Actor-Member-Id";

    private final RunStateService service;
    private RunProgressService progressService;

    public InternalRunController(RunStateService service) {
        this.service = service;
    }

    @Autowired(required = false)
    void setProgressService(RunProgressService progressService) {
        this.progressService = progressService;
    }

    @PostMapping
    public RunStateView create(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                               @Valid @RequestBody CreateRunRequest request) {
        return service.create(actor(actor), request);
    }

    @GetMapping("/{runId}")
    public RunStateView get(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                            @PathVariable UUID runId) {
        return service.get(actor(actor), runId);
    }

    @PostMapping("/{runId}/agents/start")
    public StateChangeReceipt start(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                    @PathVariable UUID runId, @Valid @RequestBody StartAgentRequest request) {
        return service.start(actor(actor), runId, request);
    }

    @PostMapping("/{runId}/results")
    public StateChangeReceipt commit(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                     @PathVariable UUID runId, @Valid @RequestBody CommitResultRequest request) {
        return service.commit(actor(actor), runId, request);
    }

    @PostMapping("/{runId}/edits")
    public StateChangeReceipt recordEdit(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                         @PathVariable UUID runId, @Valid @RequestBody RecordEditRequest request) {
        return service.recordEdit(actor(actor), runId, request);
    }

    @PostMapping("/{runId}/review-requests")
    public StateChangeReceipt requestReview(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                            @PathVariable UUID runId,
                                            @Valid @RequestBody RequestReviewRequest request) {
        return service.requestReview(actor(actor), runId, request);
    }

    @PostMapping("/{runId}/review-resolutions")
    public StateChangeReceipt resolveReview(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                            @PathVariable UUID runId,
                                            @Valid @RequestBody ResolveReviewRequest request) {
        return service.resolveReview(actor(actor), runId, request);
    }

    @PostMapping("/{runId}/inputs")
    public StateChangeReceipt submitInput(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                          @PathVariable UUID runId,
                                          @Valid @RequestBody SubmitInputRequest request) {
        return service.submitInput(actor(actor), runId, request);
    }

    @GetMapping("/{runId}/inputs")
    public RunInputsView getInputs(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                   @PathVariable UUID runId) {
        return service.getInputs(actor(actor), runId);
    }

    @PostMapping("/{runId}/calculation-context")
    public StateChangeReceipt updateCalculationContext(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID runId,
            @Valid @RequestBody UpdateCalculationContextRequest request) {
        return service.updateCalculationContext(actor(actor), runId, request);
    }

    @GetMapping("/{runId}/results/{resultId}")
    public CommittedResultView getResult(@RequestHeader(value = ACTOR_HEADER, required = false) String actor,
                                         @PathVariable UUID runId, @PathVariable String resultId) {
        return service.getResult(actor(actor), runId, resultId);
    }

    @PostMapping("/{runId}/progress")
    public AppendProgressReceipt appendProgress(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID runId,
            @Valid @RequestBody AppendProgressRequest request) {
        actor(actor);
        if (progressService == null) {
            return new AppendProgressReceipt(0);
        }
        return new AppendProgressReceipt(progressService.appendProgress(runId, request.events()));
    }

    private UUID actor(String header) {
        try {
            return UUID.fromString(header);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, X_ACTOR_MESSAGE);
        }
    }

    private static final String X_ACTOR_MESSAGE = ACTOR_HEADER + " 헤더가 필요합니다(UUID).";
}
