package com.weave.run.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.facade.CommonFacade;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunDtos.AgentStateView;
import com.weave.run.dto.RunDtos.CommitResultRequest;
import com.weave.run.dto.RunDtos.CommittedResultView;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.PendingReviewView;
import com.weave.run.dto.RunDtos.RecordEditRequest;
import com.weave.run.dto.RunDtos.RequestReviewRequest;
import com.weave.run.dto.RunDtos.ResolveReviewRequest;
import com.weave.run.dto.RunDtos.RunInputsView;
import com.weave.run.dto.RunDtos.SubmitInputRequest;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.dto.RunDtos.StartAgentRequest;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.AnalysisRunAgent;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunStatus;
import com.weave.run.entity.RunInput;
import com.weave.run.entity.RunOperation;
import com.weave.run.entity.RunReviewResolution;
import com.weave.run.entity.RunResult;
import com.weave.run.exception.RunErrorCode;
import com.weave.run.exception.RunStateException;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunOperationRepository;
import com.weave.run.repository.RunInputRepository;
import com.weave.run.repository.RunReviewResolutionRepository;
import com.weave.run.repository.RunResultRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Run 상태 영속화. 쓰기는 Run 행 잠금 → 접근 확인 → 멱등 조회 → revision 검사 → 검증/반영 → operation 기록 순서이며
 * 한 트랜잭션이다. 실패 시 전부 롤백되므로 operation은 성공한 요청만 남고 같은 operation_id로 재시도할 수 있다.
 */
@Service
public class RunStateService {

    private static final String START = "START_AGENT";
    private static final String COMMIT = "COMMIT_RESULT";
    private static final String EDIT = "RECORD_EDIT";
    private static final String REVIEW = "REQUEST_REVIEW";
    private static final String RESOLVE = "RESOLVE_REVIEW";
    private static final String INPUT = "SUBMIT_INPUT";

    private final AnalysisRunRepository runs;
    private final RunResultRepository results;
    private final RunOperationRepository operations;
    private final RunReviewResolutionRepository resolutions;
    private final RunInputRepository inputs;
    private final CommonFacade commonFacade;
    private final ChangeRequestFacade changeRequestFacade;
    private final InternalRunProperties properties;
    private final ObjectMapper objectMapper;
    private final ObjectMapper canonicalMapper;
    private final Clock clock;

    public RunStateService(AnalysisRunRepository runs, RunResultRepository results,
                           RunOperationRepository operations,
                           RunReviewResolutionRepository resolutions, RunInputRepository inputs,
                           CommonFacade commonFacade,
                           ChangeRequestFacade changeRequestFacade, InternalRunProperties properties,
                           ObjectMapper objectMapper, Clock clock) {
        this.runs = runs;
        this.results = results;
        this.operations = operations;
        this.resolutions = resolutions;
        this.inputs = inputs;
        this.commonFacade = commonFacade;
        this.changeRequestFacade = changeRequestFacade;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.canonicalMapper = objectMapper.copy()
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
                .configure(com.fasterxml.jackson.databind.MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true);
        this.clock = clock;
    }

    /** 변경요청당 Run은 하나다. 이미 있으면 그대로 돌려준다(멱등). */
    @Transactional
    public RunStateView create(UUID actorMemberId, CreateRunRequest request) {
        commonFacade.assertProjectAccess(actorMemberId, request.projectId());
        CurrentReviewItems cr = changeRequestFacade.getCurrentReviewItems(request.changeRequestId());
        if (!cr.projectId().equals(request.projectId())) {
            throw new RunStateException(RunErrorCode.NOT_FOUND, "프로젝트에 속하지 않는 변경요청입니다.");
        }
        AnalysisRun run = runs.findByChangeRequestId(request.changeRequestId()).orElseGet(() ->
                runs.saveAndFlush(AnalysisRun.create(request.projectId(), request.changeRequestId(),
                        actorMemberId, now())));
        // 최초 입력은 한 번만 고정한다(이미 있으면 기존 값을 유지).
        if (request.agent1Input() != null && request.rateCardId() != null && !request.rateCardId().isBlank()
                && inputs.findFirstByRunIdAndKindOrderByInputRevisionDesc(run.getRunId(),
                RunInput.REQUEST_INPUT).isEmpty()) {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.set("agent1_input", request.agent1Input());
            payload.put("rate_card_id", request.rateCardId());
            String json = serialize(payload);
            requirePayloadSize(json);
            inputs.save(RunInput.of(run.getRunId(), RunInput.REQUEST_INPUT, 1, json, actorMemberId, null, now()));
        }
        return toView(run);
    }

    @Transactional(readOnly = true)
    public RunStateView get(UUID actorMemberId, UUID runId) {
        AnalysisRun run = runs.findSnapshot(runId)
                .orElseThrow(() -> new RunStateException(RunErrorCode.NOT_FOUND, "Run을 찾을 수 없습니다: " + runId));
        commonFacade.assertProjectAccess(actorMemberId, run.getProjectId());
        return toView(run);
    }

    @Transactional
    public StateChangeReceipt start(UUID actorMemberId, UUID runId, StartAgentRequest request) {
        return write(actorMemberId, runId, request.operationId(), START, digest(START, request),
                request.expectedStateRevision(), (run) -> {
                    run.startAgent(request.agentType(), now());
                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                });
    }

    @Transactional
    public StateChangeReceipt commit(UUID actorMemberId, UUID runId, CommitResultRequest request) {
        String payload = serialize(request.resultPayload());
        requirePayloadSize(payload);
        return write(actorMemberId, runId, request.operationId(), COMMIT, digest(COMMIT, request),
                request.expectedStateRevision(), (run) -> {
                    if (results.existsByRunIdAndResultId(runId, request.resultId())) {
                        throw new RunStateException(RunErrorCode.RESULT_ID_CONFLICT,
                                "이미 사용된 result_id입니다: " + request.resultId());
                    }
                    OffsetDateTime now = now();
                    int revision = run.applyCommit(request.agentType(), request.resultId(),
                            request.executionStatus(), request.upstreamResultIds(),
                            request.requestedRunStatus(), now);
                    results.save(RunResult.of(runId, request.agentType(), request.resultId(), revision,
                            request.executionStatus(), request.upstreamResultIds(), payload, now));
                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), request.resultId(), revision, false);
                });
    }

    /** 사용자 수정: 기존 결과를 덮어쓰지 않고 새 result revision을 커밋한다. 수정자는 호출 사용자와 같아야 한다. */
    @Transactional
    public StateChangeReceipt recordEdit(UUID actorMemberId, UUID runId, RecordEditRequest request) {
        if (!actorMemberId.equals(request.editedBy())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "edited_by가 요청 사용자와 다릅니다.");
        }
        String payload = serialize(request.editedPayload());
        requirePayloadSize(payload);
        return write(actorMemberId, runId, request.operationId(), EDIT, digest(EDIT, request),
                request.expectedStateRevision(), (run) -> {
                    if (results.existsByRunIdAndResultId(runId, request.newResultId())) {
                        throw new RunStateException(RunErrorCode.RESULT_ID_CONFLICT,
                                "이미 사용된 result_id입니다: " + request.newResultId());
                    }
                    RunResult target = results.findByRunIdAndResultId(runId, request.targetResultId())
                            .orElseThrow(() -> new RunStateException(RunErrorCode.RESULT_NOT_FOUND,
                                    "결과를 찾을 수 없습니다: " + request.targetResultId()));
                    if (target.getAgentType() != request.agentType()) {
                        throw new RunStateException(RunErrorCode.INVALID_STATE_TRANSITION,
                                "수정 대상이 " + request.agentType().wire() + "의 결과가 아닙니다.");
                    }
                    OffsetDateTime now = now();
                    int revision = run.applyEdit(request.agentType(), request.targetResultId(),
                            request.newResultId(), target.getUpstreamResultIds(), now);
                    results.save(RunResult.of(runId, request.agentType(), request.newResultId(), revision,
                            ResultExecutionStatus.COMPLETED, target.getUpstreamResultIds(), payload, now)
                            .markEdit(request.editedBy(), request.targetResultId(), request.reason()));
                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), request.newResultId(), revision, false);
                });
    }

    @Transactional
    public StateChangeReceipt requestReview(UUID actorMemberId, UUID runId, RequestReviewRequest request) {
        return write(actorMemberId, runId, request.operationId(), REVIEW, digest(REVIEW, request),
                request.expectedStateRevision(), (run) -> {
                    if (request.targetResultId() != null
                            && !results.existsByRunIdAndResultId(runId, request.targetResultId())) {
                        throw new RunStateException(RunErrorCode.RESULT_NOT_FOUND,
                                "결과를 찾을 수 없습니다: " + request.targetResultId());
                    }
                    run.requestReview(request.agentType(), request.targetResultId(), request.reason(),
                            request.kind(), now());
                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                });
    }

    /** 검토/입력 대기를 해제한다. 해제자는 호출 사용자와 같아야 하며 결정은 감사 이력에 남는다. */
    @Transactional
    public StateChangeReceipt resolveReview(UUID actorMemberId, UUID runId, ResolveReviewRequest request) {
        if (!actorMemberId.equals(request.resolvedBy())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "resolved_by가 요청 사용자와 다릅니다.");
        }
        return write(actorMemberId, runId, request.operationId(), RESOLVE, digest(RESOLVE, request),
                request.expectedStateRevision(), (run) -> {
                    var agent = run.getPendingAgentType();
                    String kind = run.getPendingKind();
                    String target = run.getPendingTargetResultId();
                    OffsetDateTime now = now();
                    run.resolveReview(now, RunStatus.valueOf(request.requestedRunStatus()));
                    resolutions.save(RunReviewResolution.of(runId, request.operationId(), agent, kind, target,
                            request.decision(), request.resolvedBy(), request.comment(), now));
                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                });
    }

    /** 입력 문서를 추가하고 state_revision을 올린다. Agent 상태·결과는 바꾸지 않는다. */
    @Transactional
    public StateChangeReceipt submitInput(UUID actorMemberId, UUID runId, SubmitInputRequest request) {
        if (!actorMemberId.equals(request.submittedBy())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "submitted_by가 요청 사용자와 다릅니다.");
        }
        String payload = serialize(request.payload());
        requirePayloadSize(payload);
        return write(actorMemberId, runId, request.operationId(), INPUT, digest(INPUT, request),
                request.expectedStateRevision(), (run) -> {
                    int next = inputs.findFirstByRunIdAndKindOrderByInputRevisionDesc(runId, request.kind())
                            .map(i -> i.getInputRevision() + 1).orElse(1);
                    OffsetDateTime now = now();
                    inputs.save(RunInput.of(runId, request.kind(), next, payload, request.submittedBy(),
                            request.operationId(), now));
                    run.recordInput(now);
                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                });
    }

    @Transactional(readOnly = true)
    public RunInputsView getInputs(UUID actorMemberId, UUID runId) {
        AnalysisRun run = runs.findSnapshot(runId)
                .orElseThrow(() -> new RunStateException(RunErrorCode.NOT_FOUND, "Run을 찾을 수 없습니다: " + runId));
        commonFacade.assertProjectAccess(actorMemberId, run.getProjectId());
        RunInput request = inputs.findFirstByRunIdAndKindOrderByInputRevisionDesc(runId, RunInput.REQUEST_INPUT)
                .orElseThrow(() -> new RunStateException(RunErrorCode.INPUT_NOT_FOUND,
                        "Run의 최초 입력이 저장되어 있지 않습니다: " + runId));
        ObjectNode body = parse(request.getPayload());
        var review = inputs.findFirstByRunIdAndKindOrderByInputRevisionDesc(runId, RunInput.PM_REVIEW);
        return new RunInputsView(runId, body.get("agent1_input"), body.path("rate_card_id").asText(null),
                review.map(r -> (JsonNode) parse(r.getPayload())).orElse(null),
                review.map(RunInput::getInputRevision).orElse(null));
    }

    @Transactional(readOnly = true)
    public CommittedResultView getResult(UUID actorMemberId, UUID runId, String resultId) {
        AnalysisRun run = runs.findSnapshot(runId)
                .orElseThrow(() -> new RunStateException(RunErrorCode.NOT_FOUND, "Run을 찾을 수 없습니다: " + runId));
        commonFacade.assertProjectAccess(actorMemberId, run.getProjectId());
        RunResult result = results.findByRunIdAndResultId(runId, resultId)
                .orElseThrow(() -> new RunStateException(RunErrorCode.RESULT_NOT_FOUND,
                        "결과를 찾을 수 없습니다: " + resultId));
        boolean current = resultId.equals(run.agent(result.getAgentType()).getCurrentResultId());
        return new CommittedResultView(runId, result.getAgentType(), result.getResultId(),
                result.getResultRevision(), result.getExecutionStatus(), result.getUpstreamResultIds(),
                parse(result.getResultPayload()), result.getCreatedAt(), current);
    }

    private void requirePayloadSize(String payload) {
        if (payload.getBytes(StandardCharsets.UTF_8).length > properties.maxPayloadBytes()) {
            throw new RunStateException(RunErrorCode.PAYLOAD_TOO_LARGE,
                    "payload가 " + properties.maxPayloadBytes() + " bytes를 넘었습니다.");
        }
    }

    private StateChangeReceipt write(UUID actorMemberId, UUID runId, String operationId, String type,
                                     String digest, long expectedRevision,
                                     java.util.function.Function<AnalysisRun, StateChangeReceipt> apply) {
        AnalysisRun run = runs.findForUpdate(runId)
                .orElseThrow(() -> new RunStateException(RunErrorCode.NOT_FOUND, "Run을 찾을 수 없습니다: " + runId));
        commonFacade.assertProjectAccess(actorMemberId, run.getProjectId());

        var existing = operations.findByRunIdAndOperationId(runId, operationId);
        if (existing.isPresent()) {
            RunOperation op = existing.get();
            if (!op.getRequestType().equals(type) || !op.getRequestDigest().equals(digest)) {
                throw new RunStateException(RunErrorCode.OPERATION_CONFLICT,
                        "operation_id가 다른 요청에 이미 사용되었습니다: " + operationId);
            }
            return readReceipt(op.getReceipt()).asReplay();
        }

        run.requireRevision(expectedRevision);
        StateChangeReceipt receipt = apply.apply(run);
        operations.save(RunOperation.of(runId, operationId, type, digest, serialize(receipt), now()));
        runs.flush();
        return receipt;
    }

    private RunStateView toView(AnalysisRun run) {
        Map<String, AgentStateView> agents = new LinkedHashMap<>();
        for (AgentType type : AgentType.values()) {
            AnalysisRunAgent a = run.agent(type);
            agents.put(type.wire(), new AgentStateView(a.getStatus(), a.getCurrentResultId(),
                    a.getResultRevision(), a.getUpstreamResultIds(), a.isStale()));
        }
        PendingReviewView pending = run.hasPendingReview()
                ? new PendingReviewView(run.getPendingAgentType(), run.getPendingTargetResultId(),
                run.getPendingReason(), run.getPendingKind())
                : null;
        return new RunStateView(run.getRunId(), run.getStateRevision(), run.getStatus(), agents, pending);
    }

    /** 재전송 판별용 지문. expected_state_revision은 재시도 사이에 바뀔 수 있어 제외한다. */
    private String digest(String type, Object request) {
        try {
            ObjectNode node = canonicalMapper.valueToTree(request);
            node.remove("expected_state_revision");
            String canonical = type + ":" + canonicalMapper.writeValueAsString(
                    canonicalMapper.treeToValue(node, Object.class));
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("요청 지문 계산 실패", e);
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("직렬화 실패", e);
        }
    }

    private ObjectNode parse(String json) {
        try {
            return (ObjectNode) objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("저장된 결과 payload를 읽을 수 없습니다.", e);
        }
    }

    private StateChangeReceipt readReceipt(String json) {
        try {
            return objectMapper.readValue(json, StateChangeReceipt.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("저장된 receipt를 읽을 수 없습니다.", e);
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
