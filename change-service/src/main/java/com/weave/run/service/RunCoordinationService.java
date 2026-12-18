package com.weave.run.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.dto.AgreementDtos.ProposalCreateRequest;
import com.weave.agreement.dto.AgreementDtos.ProposalResponse;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunCoordinationDtos.AcquireExecutionRequest;
import com.weave.run.dto.RunCoordinationDtos.AnswerQuestionRequest;
import com.weave.run.dto.RunCoordinationDtos.CoordinatedRunView;
import com.weave.run.dto.RunCoordinationDtos.ExecutionLeaseView;
import com.weave.run.dto.RunCoordinationDtos.ExecutionReceiptView;
import com.weave.run.dto.RunCoordinationDtos.FencedCommitRequest;
import com.weave.run.dto.RunCoordinationDtos.FinalReviewDecisionRequest;
import com.weave.run.dto.RunCoordinationDtos.FinishUnchangedRequest;
import com.weave.run.dto.RunCoordinationDtos.RequestFinalReviewRequest;
import com.weave.run.dto.RunCoordinationDtos.ReserveLlmAttemptRequest;
import com.weave.run.dto.RunCoordinationDtos.ResumeRunRequest;
import com.weave.run.dto.RunCoordinationDtos.ReviewBundleView;
import com.weave.run.dto.RunCoordinationDtos.SaveCoordinationRequest;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.entity.AgentStatus;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.AnalysisRunAgent;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunCoordination;
import com.weave.run.entity.RunOperation;
import com.weave.run.entity.RunResult;
import com.weave.run.entity.RunStatus;
import com.weave.run.exception.RunErrorCode;
import com.weave.run.exception.RunStateException;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunCoordinationRepository;
import com.weave.run.repository.RunOperationRepository;
import com.weave.run.repository.RunResultRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunCoordinationService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RunCoordinationService.class);

    private static final String ACQUIRE = "ACQUIRE_EXECUTION";
    private static final String COMMIT = "COMMIT_EXECUTION";
    private static final String FINISH_UNCHANGED = "FINISH_UNCHANGED";
    private static final String SAVE_COORD = "SAVE_COORDINATION";
    private static final String ANSWER_QUESTION = "ANSWER_QUESTION";
    private static final String REQUEST_FINAL_REVIEW = "REQUEST_FINAL_REVIEW";
    private static final String FINAL_REVIEW_DECISION = "FINAL_REVIEW_DECISION";
    private static final String RESERVE_LLM = "RESERVE_LLM_ATTEMPT";
    private static final String RESUME = "RESUME_RUN";
    private static final String REANALYZE = "REANALYZE_RUN";

    private final AnalysisRunRepository runs;
    private final RunResultRepository results;
    private final RunOperationRepository operations;
    private final RunCoordinationRepository coordinations;
    private final RunStateService runStateService;
    private final RunAuthorizationGateway authorizationGateway;
    private final ChangeRequestFacade changeRequestFacade;
    private final EstimateFacade estimateFacade;
    private final AgreementFacade agreementFacade;
    private final InternalRunProperties properties;
    private final ObjectMapper objectMapper;
    private final ObjectMapper canonicalMapper;
    private final Clock clock;
    private final RunContinuationStore continuationStore;

    public RunCoordinationService(AnalysisRunRepository runs, RunResultRepository results,
                                  RunOperationRepository operations, RunCoordinationRepository coordinations,
                                  RunStateService runStateService, RunAuthorizationGateway authorizationGateway,
                                  ChangeRequestFacade changeRequestFacade,
                                  EstimateFacade estimateFacade,
                                  AgreementFacade agreementFacade,
                                  InternalRunProperties properties, ObjectMapper objectMapper, Clock clock, RunContinuationStore continuationStore) {
        this.runs = runs;
        this.results = results;
        this.operations = operations;
        this.coordinations = coordinations;
        this.runStateService = runStateService;
        this.authorizationGateway = authorizationGateway;
        this.changeRequestFacade = changeRequestFacade;
        this.estimateFacade = estimateFacade;
        this.agreementFacade = agreementFacade;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.canonicalMapper = objectMapper.copy()
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
                .configure(com.fasterxml.jackson.databind.MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true);
        this.clock = clock;
        this.continuationStore = continuationStore;
    }

    @Transactional
    public UUID ensureContinuation(UUID actor, UUID runId) {
        return continuationStore.ensure(runId, actor);
    }

    @Transactional
    public void markContinuationDispatched(UUID runId, UUID generation, int graceSeconds) {
        continuationStore.markDispatched(runId, generation, graceSeconds);
    }

    @Transactional(readOnly = true)
    public CoordinatedRunView getCoordinatedRun(UUID actorMemberId, UUID runId) {
        AnalysisRun run = runs.findSnapshot(runId)
                .orElseThrow(() -> new RunStateException(RunErrorCode.NOT_FOUND, "Run을 찾을 수 없습니다: " + runId));
        authorizationGateway.assertProjectAccess(actorMemberId, run.getProjectId());

        RunCoordination coord = coordinations.findByRunId(runId).orElse(null);
        JsonNode coordinationState = coord != null ? parse(coord.getCoordinationState()) : defaultCoordinationState();
        Map<String, ExecutionLeaseView> leases = coord != null ? parseLeases(coord.getExecutionLeases()) : Collections.emptyMap();
        ReviewBundleView reviewBundle = coord != null && coord.getReviewBundle() != null
                ? parseReviewBundle(coord.getReviewBundle()) : null;

        return new CoordinatedRunView(runStateService.toView(run), coordinationState, leases, reviewBundle);
    }

    @Transactional
    public ExecutionReceiptView acquireExecution(UUID actorMemberId, UUID runId, AcquireExecutionRequest request) {
        return write(actorMemberId, runId, request.operationId(), ACQUIRE, digest(ACQUIRE, request),
                request.expectedStateRevision(), (run, coord) -> {
                    if (run.hasPendingReview() || run.getStatus().isWaitingForUser()) {
                        throw invalid("Resolve pending input/review first");
                    }
                    ObjectNode coordState = (ObjectNode) parse(coord.getCoordinationState());
                    if (hasOpenBlockingQuestions(coordState)) {
                        throw invalid("Blocking PM questions must be answered first");
                    }
                    Map<String, ExecutionLeaseView> leases = parseLeases(coord.getExecutionLeases());
                    AgentType agentType = request.agentType();

                    // 선행 결과 확인
                    List<String> upstream = new ArrayList<>();
                    for (AgentType pre : agentType.prerequisites()) {
                        AnalysisRunAgent dep = run.agent(pre);
                        if (dep.getStatus() != AgentStatus.COMPLETED || dep.getCurrentResultId() == null || dep.isStale()) {
                            throw invalid("Prerequisite result is unavailable or stale");
                        }
                        upstream.add(dep.getCurrentResultId());
                    }

                    OffsetDateTime now = now();
                    if (run.agent(agentType).getStatus() == AgentStatus.RUNNING) {
                        ExecutionLeaseView active = leases.get(agentType.wire());
                        if (active == null || active.expiresAt().isAfter(now) || !request.recoverExpiredOr()) {
                            throw invalid("Execution is still owned by another worker");
                        }
                    }

                    String token = UUID.randomUUID().toString().replace("-", "");
                    OffsetDateTime expiresAt = now.plusSeconds(request.leaseSecondsOr());
                    leases.put(agentType.wire(), new ExecutionLeaseView(token, expiresAt, upstream));

                    run.markAgentRunning(agentType, now);
                    coord.update(serialize(coordState), serialize(leases), null, now);

                    return new ExecutionReceiptView(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false, token);
                }, ExecutionReceiptView.class);
    }

    @Transactional
    public StateChangeReceipt commitExecution(UUID actorMemberId, UUID runId, FencedCommitRequest request) {
        if (request.requestedRunStatus() == RunStatus.COMPLETED) {
            throw invalid("Fenced commit required; only final_review may complete Run");
        }
        String payload = serialize(request.resultPayload());
        requirePayloadSize(payload);

        return write(actorMemberId, runId, request.operationId(), COMMIT, digest(COMMIT, request),
                request.expectedStateRevision(), (run, coord) -> {
                    Map<String, ExecutionLeaseView> leases = parseLeases(coord.getExecutionLeases());
                    ExecutionLeaseView lease = leases.get(request.agentType().wire());
                    OffsetDateTime now = now();

                    validateLease(run, request.agentType(), request.executionToken(), lease, now);

                    if (results.existsByRunIdAndResultId(runId, request.resultId())) {
                        throw new RunStateException(RunErrorCode.RESULT_ID_CONFLICT,
                                "이미 사용된 result_id입니다: " + request.resultId());
                    }

                    JsonNode previousAgent3 = null;
                    if (request.agentType() == AgentType.AGENT3) {
                        String previousId = run.agent(AgentType.AGENT3).getCurrentResultId();
                        if (previousId != null) {
                            previousAgent3 = results.findByRunIdAndResultId(runId, previousId)
                                    .map(r -> parse(r.getResultPayload())).orElse(null);
                        }
                    }
                    int revision = run.applyCommit(request.agentType(), request.resultId(),
                            request.executionStatus(), request.upstreamResultIds(),
                            request.requestedRunStatus(), now);
                    results.save(RunResult.of(runId, request.agentType(), request.resultId(), revision,
                            request.executionStatus(), request.upstreamResultIds(), payload, now));

                    if (request.agentType() == AgentType.AGENT1
                            && request.executionStatus() == ResultExecutionStatus.COMPLETED) {
                        trySyncRequestItems(run, request.resultPayload(), actorMemberId);
                    }
                    if (request.agentType() == AgentType.AGENT3
                            && request.executionStatus() == ResultExecutionStatus.COMPLETED) {
                        JsonNode payloadNode = request.resultPayload();
                        if (payloadNode != null && payloadNode.path("estimates").isArray()
                                && (previousAgent3 == null
                                    || !previousAgent3.path("estimates").equals(payloadNode.path("estimates"))
                                    || !previousAgent3.path("source").equals(payloadNode.path("source")))) {
                            trySyncEstimateLines(run, payloadNode, actorMemberId);
                        }
                    }

                    if (request.agentType() == AgentType.AGENT1
                            && request.executionStatus() == ResultExecutionStatus.COMPLETED
                            && !"ERROR".equals(request.resultPayload().path("status").asText())) {
                        var node = request.resultPayload();
                        for (String field : List.of("summary", "title")) {
                            if (node.hasNonNull(field) && !node.path(field).isTextual()) {
                                throw invalid("Agent 1 " + field + " must be text");
                            }
                        }
                        String summary = node.path("summary").asText("");
                        String title = node.path("title").asText("");
                        if (!summary.isBlank() || !title.isBlank()) {
                            var source = runStateService.sourceReference(actorMemberId, runId);
                            changeRequestFacade.updateSourceAnalysis(run.getChangeRequestId(), source, summary, title);
                        }
                    }

                    leases.remove(request.agentType().wire());
                    coord.update(coord.getCoordinationState(), serialize(leases), null, now);

                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), request.resultId(), revision, false);
                }, StateChangeReceipt.class);
    }

    @Transactional
    public StateChangeReceipt finishUnchanged(UUID actorMemberId, UUID runId, FinishUnchangedRequest request) {
        return write(actorMemberId, runId, request.operationId(), FINISH_UNCHANGED, digest(FINISH_UNCHANGED, request),
                request.expectedStateRevision(), (run, coord) -> {
                    Map<String, ExecutionLeaseView> leases = parseLeases(coord.getExecutionLeases());
                    ExecutionLeaseView lease = leases.get(request.agentType().wire());
                    OffsetDateTime now = now();

                    validateLease(run, request.agentType(), request.executionToken(), lease, now);

                    AnalysisRunAgent agent = run.agent(request.agentType());
                    if (agent.isStale() || !request.targetResultId().equals(agent.getCurrentResultId())) {
                        throw invalid("No unchanged current result");
                    }

                    RunResult old = results.findByRunIdAndResultId(runId, request.targetResultId())
                            .orElseThrow(() -> new RunStateException(RunErrorCode.RESULT_NOT_FOUND,
                                    "결과를 찾을 수 없습니다: " + request.targetResultId()));

                    if (!old.getUpstreamResultIds().equals(lease.upstreamResultIds())) {
                        throw invalid("Changed output/upstream must create a new result");
                    }

                    String oldFingerprint = payloadFingerprint(parse(old.getResultPayload()));
                    String newFingerprint = payloadFingerprint(request.observedPayload());
                    if (!oldFingerprint.equals(newFingerprint)) {
                        throw invalid("Changed output/upstream must create a new result");
                    }

                    run.completeUnchanged(request.agentType(), now);
                    leases.remove(request.agentType().wire());
                    coord.update(coord.getCoordinationState(), serialize(leases), coord.getReviewBundle(), now);

                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), old.getResultId(), old.getResultRevision(), false);
                }, StateChangeReceipt.class);
    }

    @Transactional
    public StateChangeReceipt saveCoordination(UUID actorMemberId, UUID runId, SaveCoordinationRequest request) {
        return saveCoordination(actorMemberId, runId, request, false);
    }

    @Transactional
    public StateChangeReceipt saveCoordinationLegacy(UUID actorMemberId, UUID runId, SaveCoordinationRequest request) {
        return saveCoordination(actorMemberId, runId, request, true);
    }

    private StateChangeReceipt saveCoordination(UUID actorMemberId, UUID runId, SaveCoordinationRequest request, boolean legacy) {
        return write(actorMemberId, runId, request.operationId(), SAVE_COORD, digest(SAVE_COORD, request),
                request.expectedStateRevision(), (run, coord) -> {
                    ObjectNode oldState = (ObjectNode) parse(coord.getCoordinationState());
                    ObjectNode newState = (ObjectNode) request.state().deepCopy();
                    // Preserve additive policy when an older AI reader omits it.
                    RunCoordinationContract.preserveLegacyMetadata(oldState, newState);
                    if (legacy) {
                        RunCoordinationContract.preserveLegacyMetadata(oldState, newState);
                        // The old reader may rephrase an owned unknown hold using its
                        // historical exact text; retain its authoritative ownership.
                        if (ownsUnknownHold(oldState) && unknownBlockingQuestions(oldState).stream()
                                .anyMatch(q -> unknownHoldReason(q, true).equals(newState.path("hold_reason").asText()))) {
                            newState.set("hold_reason", oldState.path("hold_reason").deepCopy());
                        }
                    }
                    RunCoordinationContract.normalizeAddedDefaults(oldState, newState);
                    Map<String, ExecutionLeaseView> leases = parseLeases(coord.getExecutionLeases());
                    OffsetDateTime now = now();

                    // 카운터 감소 검증
                    if (newState.path("llm_calls").asInt(0) < oldState.path("llm_calls").asInt(0)
                            || newState.path("segment_llm_calls").asInt(0) < oldState.path("segment_llm_calls").asInt(0)
                            || newState.path("segment_steps").asInt(0) < oldState.path("segment_steps").asInt(0)) {
                        throw invalid("Counters cannot be reset by a state update");
                    }

                    // 조사 횟수 감소 검증
                    JsonNode oldResearch = oldState.path("research_attempts");
                    JsonNode newResearch = newState.path("research_attempts");
                    if (oldResearch.isObject() && newResearch.isObject()) {
                        Iterator<Map.Entry<String, JsonNode>> it = oldResearch.fields();
                        while (it.hasNext()) {
                            var entry = it.next();
                            if (newResearch.path(entry.getKey()).asInt(0) < entry.getValue().asInt(0)) {
                                throw invalid("Research counters cannot decrease");
                            }
                        }
                    }

                    // answers는 saveCoordination으로 수정 불가 (answerQuestion 전용)
                    if (!canonicalJson(oldState.path("answers")).equals(canonicalJson(newState.path("answers")))) {
                        throw invalid("Answers must use the atomic answer endpoint");
                    }

                    // 질문 검증: 기존 질문 보존, 새 미해결 질문 최대 4개
                    Map<String, JsonNode> oldQ = mapQuestions(oldState.path("questions"));
                    Map<String, JsonNode> newQ = mapQuestions(newState.path("questions"));
                    for (Map.Entry<String, JsonNode> entry : oldQ.entrySet()) {
                        JsonNode cur = newQ.get(entry.getKey());
                        if (cur == null || !canonicalJson(cur).equals(canonicalJson(entry.getValue()))) {
                            if (cur == null) for (JsonNode candidate : newQ.values())
                                for (JsonNode binding : candidate.path("bindings"))
                                    if (entry.getKey().equals(binding.path("question_id").asText())) cur = candidate;
                            if (!QuestionBindings.canReplace(entry.getValue(), cur, oldState))
                                throw invalid("Existing questions/answers must be preserved");
                        }
                    }
                    for (JsonNode question : newQ.values())
                        if (!QuestionBindings.validBindings(question)) throw invalid("Invalid question bindings");
                    Map<String, String> bindingOwners = new java.util.HashMap<>();
                    newQ.keySet().forEach(id -> bindingOwners.put(id, id));
                    for (JsonNode question : newQ.values()) for (JsonNode binding : question.path("bindings")) {
                        String id = binding.path("question_id").asText(), owner = question.path("question_id").asText();
                        String previousOwner = bindingOwners.putIfAbsent(id, owner);
                        if (previousOwner != null && !previousOwner.equals(owner)) throw invalid("Question binding belongs to multiple questions");
                    }

                    List<JsonNode> added = new ArrayList<>();
                    for (Map.Entry<String, JsonNode> entry : newQ.entrySet()) {
                        if (!oldQ.containsKey(entry.getKey())) {
                            validateQuestionPolicy(entry.getValue());
                            added.add(entry.getValue());
                        }
                    }
                    if (!questionsWithinLimits(newQ, added)) {
                        throw invalid("At most four new, unanswered questions per request version");
                    }

                    if (hasOpenBlockingQuestions(newState)) {
                        if (!leases.isEmpty()) {
                            throw invalid("Close execution before publishing PM questions");
                        }
                        run.setRunStatus(RunStatus.WAITING_INPUT);
                    }

                    boolean questionsChanged = !canonicalJson(oldState.path("questions")).equals(canonicalJson(newState.path("questions")));
                    boolean quotesChanged = !canonicalJson(oldState.path("quote_links")).equals(canonicalJson(newState.path("quote_links")));
                    boolean conditionalChanged = !canonicalArrayOrEmpty(oldState.path("conditional_item_ids"))
                            .equals(canonicalArrayOrEmpty(newState.path("conditional_item_ids")));
                    String reviewBundle = coord.getReviewBundle();

                    if (questionsChanged || quotesChanged || conditionalChanged) {
                        reviewBundle = null;
                        if (run.hasPendingReview() && run.getStatus() == RunStatus.WAITING_PM_REVIEW) {
                            run.clearPendingReview(now);
                            run.setRunStatus(RunStatus.RUNNING);
                        }
                        if ((quotesChanged || conditionalChanged) && run.agent(AgentType.AGENT3).getCurrentResultId() != null) {
                            run.markAgentStale(AgentType.AGENT3);
                        }
                    }

                    run.touchRevision(now);
                    coord.update(serialize(newState), serialize(leases), reviewBundle, now);

                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                }, StateChangeReceipt.class);
    }

    @Transactional
    public StateChangeReceipt answerQuestion(UUID actorMemberId, UUID runId, AnswerQuestionRequest request) {
        return write(actorMemberId, runId, request.operationId(), ANSWER_QUESTION, digest(ANSWER_QUESTION, request),
                request.expectedStateRevision(), (run, coord) -> {
                    ObjectNode coordState = (ObjectNode) parse(coord.getCoordinationState());
                    ArrayNode questions = (ArrayNode) coordState.path("questions");
                    ObjectNode targetQuestion = null;
                    for (JsonNode q : questions) {
                        boolean matches = request.questionId().equals(q.path("question_id").asText());
                        for (var binding : q.path("bindings")) if (request.questionId().equals(binding.path("question_id").asText())) matches = true;
                        if (matches) {
                            targetQuestion = (ObjectNode) q;
                            break;
                        }
                    }
                    boolean supplement = request.supplementOr();
                    if (targetQuestion == null || (supplement ? !isUnknownQuestion(targetQuestion)
                            : !"open".equals(targetQuestion.path("status").asText()))) {
                        throw invalid("Question is not open for answers");
                    }
                    if (supplement && (run.getStatus() == RunStatus.COMPLETED || run.getStatus() == RunStatus.FAILED
                            || run.getStatus() == RunStatus.QUEUED || !parseLeases(coord.getExecutionLeases()).isEmpty())) {
                        throw invalid("Unknown answers can only be supplemented on an idle, unfinished run");
                    }
                    boolean ownsHold = supplement && ownsUnknownHold(coordState);
                    // 필수 질문은 답을 기다리는 동안(WAITING_INPUT)만 받는다. 초안 모드의 확인 필요 사항(비차단)은
                    // 초안 완료 뒤에도 답할 수 있고, 최종 승인 전까지 받는다(답은 AI 재분석 때 반영)
                    boolean blockingQuestion = targetQuestion.path("blocking").asBoolean(true);
                    if (!supplement && (blockingQuestion ? run.getStatus() != RunStatus.WAITING_INPUT : run.getStatus() == RunStatus.COMPLETED)) {
                        throw invalid("Question is not open for answers");
                    }

                    String answer = request.answer().trim();
                    if (answer.isEmpty()) {
                        throw invalid("Answer must not be blank");
                    }

                    boolean unknown = "unknown".equalsIgnoreCase(request.dispositionOr())
                            || Set.of("모름", "모르겠어요", "unknown", "확인 필요", "현재 확인 불가").contains(answer.toLowerCase());

                    if (!unknown && !targetQuestion.path("allow_other").asBoolean(true)) {
                        boolean allowed = false;
                        for (JsonNode choice : targetQuestion.path("choices")) {
                            if (choice.asText().equals(answer)) {
                                allowed = true;
                                break;
                            }
                        }
                        if (!allowed) {
                            throw invalid("Select one of the allowed choices");
                        }
                    }

                    OffsetDateTime now = now();
                    appendAnswerHistory(targetQuestion, coordState, answer, unknown, actorMemberId, request.operationId(), now);
                    targetQuestion.put("answer", answer);
                    targetQuestion.put("status", "resolved");
                    // AI 총괄은 '모름'으로 닫힌 필수 질문을 이 값으로 구분한다 (가정으로 진행하거나 '모름' 사유로 보류)
                    targetQuestion.put("disposition", unknown ? "unknown" : "provided");

                    // 공통 Answer 추가
                    ArrayNode answers = (ArrayNode) coordState.path("answers");
                    if (answers == null || answers.isMissingNode()) {
                        answers = coordState.putArray("answers");
                    }
                    ObjectNode ansNode = answers.addObject();
                    ansNode.put("answer_id", "answer-" + request.operationId());
                    ansNode.put("question_id", targetQuestion.path("question_id").asText());
                    ansNode.put("text", answer);
                    ansNode.put("answered_by", "pm");
                    ansNode.put("answered_at", now.toString());
                    ansNode.put("verified", false);

                    // 초안 모드의 확인 필요 사항(비차단 질문)은 답만 기록한다. 실행을 다시 돌리지 않고
                    // PM이 'AI 재분석'을 누를 때 영향 산정에 반영된다(범위 판단은 다시 하지 않는다)
                    boolean draftQuestion = !targetQuestion.path("blocking").asBoolean(true);
                    boolean policyAnswer = targetQuestion.path("policy").isObject();
                    if (supplement) {
                        reconcileUnknownHold(coordState, ownsHold);
                        if (!unknown) retireUnknownAssumptions(coordState, targetQuestion);
                    }
                    if (!draftQuestion && !hasOpenBlockingQuestions(coordState)
                            && (!supplement || unknownBlockingQuestions(coordState).isEmpty())) {
                        run.setRunStatus(RunStatus.RUNNING);
                        run.clearPendingReview(now);
                        coordState.put("segment_steps", 0);
                        coordState.put("segment_llm_calls", 0);
                    }

                    if (!unknown && policyAnswer) {
                        // Only the explicitly affected stages become stale; an
                        // A3 condition must not rerun A1/A2. Keep all result history.
                        for (var affected : targetQuestion.path("policy").path("affected_stages")) {
                            AgentType type = switch (affected.asText()) {
                                case "agent1" -> AgentType.AGENT1;
                                case "agent2" -> AgentType.AGENT2;
                                case "agent3" -> AgentType.AGENT3;
                                default -> throw invalid("Invalid affected stage");
                            };
                            if (run.agent(type).getCurrentResultId() != null) run.markAgentStale(type);
                        }
                        run.clearPendingReview(now);
                        run.setRunStatus(hasOpenBlockingQuestions(coordState) ? RunStatus.WAITING_INPUT : RunStatus.RUNNING);
                        coordState.put("segment_steps", 0);
                        coordState.put("segment_llm_calls", 0);
                        retireUnknownAssumptions(coordState, targetQuestion);
                        if ("미확정 항목·단가·계약 판단이 남아 있어 최종 확정을 보류합니다."
                                .equals(coordState.path("hold_reason").asText())) coordState.putNull("hold_reason");
                    } else if (!unknown && !draftQuestion) {
                        String stage = targetQuestion.path("stage").asText("agent2");
                        if ("agent1".equals(stage)) {
                            run.markAgentStale(AgentType.AGENT1);
                            run.markAgentStale(AgentType.AGENT2);
                            run.markAgentStale(AgentType.AGENT3);
                        } else if ("agent3".equals(stage) && isEstimationOnlyQuestion(targetQuestion)) {
                            run.markAgentStale(AgentType.AGENT3);
                        } else {
                            run.markAgentStale(AgentType.AGENT2);
                            run.markAgentStale(AgentType.AGENT3);
                        }
                    }

                    run.touchRevision(now);
                    coord.update(serialize(coordState), coord.getExecutionLeases(), null, now);

                    if ((!draftQuestion || (policyAnswer && !unknown)) && run.getStatus() == RunStatus.RUNNING) continuationStore.request(runId, actorMemberId);
                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                }, StateChangeReceipt.class);
    }

    private boolean isUnknownQuestion(JsonNode q) {
        return "resolved".equals(q.path("status").asText()) && "unknown".equals(q.path("disposition").asText());
    }

    private List<JsonNode> unknownBlockingQuestions(JsonNode state) {
        List<JsonNode> pending = new ArrayList<>();
        for (JsonNode q : state.path("questions")) {
            if (q.path("blocking").asBoolean(true) && isUnknownQuestion(q)) pending.add(q);
        }
        return pending;
    }

    private String unknownHoldReason(JsonNode question, boolean legacy) {
        return "필수 확인 사항이 '모름'으로 남아 분석을 보류합니다: " + question.path("text").asText() + " "
                + (legacy ? "담당자가 확인한 뒤 요청 내용을 보완해 다시 진행해 주세요."
                          : "질문에 답변을 보완하면 분석을 이어갈 수 있습니다.");
    }

    private boolean ownsUnknownHold(JsonNode state) {
        String reason = state.path("hold_reason").asText("");
        JsonNode owner = state.path("question_hold");
        if (owner.isObject()) return !reason.isBlank() && reason.equals(owner.path("reason").asText())
                && owner.path("question_ids").isArray() && !owner.path("question_ids").isEmpty();
        // Compatibility for persisted holds created before question_hold existed. Exact known text only.
        return !reason.isBlank() && unknownBlockingQuestions(state).stream()
                .anyMatch(q -> reason.equals(unknownHoldReason(q, true)) || reason.equals(unknownHoldReason(q, false)));
    }

    private void reconcileUnknownHold(ObjectNode state, boolean owned) {
        List<JsonNode> remaining = unknownBlockingQuestions(state);
        if (owned || state.path("hold_reason").asText("").isBlank()) {
            if (remaining.isEmpty()) {
                state.putNull("hold_reason");
                state.putNull("question_hold");
            } else {
                String reason = unknownHoldReason(remaining.get(0), false);
                state.put("hold_reason", reason);
                ObjectNode owner = state.putObject("question_hold");
                owner.put("reason", reason);
                ArrayNode ids = owner.putArray("question_ids");
                remaining.forEach(q -> ids.add(q.path("question_id").asText()));
            }
        }
    }

    private void appendAnswerHistory(ObjectNode question, JsonNode state, String answer, boolean unknown,
                                    UUID actor, String operationId, OffsetDateTime now) {
        ArrayNode history = question.path("answer_history").isArray()
                ? (ArrayNode) question.path("answer_history") : question.putArray("answer_history");
        if (history.isEmpty() && "resolved".equals(question.path("status").asText())) {
            ObjectNode prior = history.addObject();
            prior.put("answer", question.path("answer").asText());
            prior.put("disposition", question.path("disposition").asText("provided"));
            // Historical authors/times are unknown unless present in the stored answer event.
            for (JsonNode event : state.path("answers")) {
                if (question.path("question_id").asText().equals(event.path("question_id").asText())) {
                    prior.set("answer_id", event.path("answer_id"));
                    prior.set("answered_at", event.path("answered_at"));
                }
            }
        }
        ObjectNode event = history.addObject();
        event.put("answer_id", "answer-" + operationId);
        event.put("answer", answer);
        event.put("disposition", unknown ? "unknown" : "provided");
        event.put("answered_at", now.toString());
        event.put("actor_member_id", actor.toString());
    }

    private void retireUnknownAssumptions(ObjectNode state, JsonNode question) {
        if (!state.path("assumptions").isArray()) return;
        ArrayNode kept = objectMapper.createArrayNode();
        for (JsonNode a : state.path("assumptions")) {
            boolean linked = false;
            for (JsonNode gap : question.path("gap_ids")) {
                for (JsonNode ref : a.path("gap_ids")) if (gap.equals(ref)) linked = true;
            }
            boolean gate = question.path("policy").isObject() && a.path("slot").asText().startsWith("gate:");
            if ((!"unknown".equals(a.path("kind").asText()) && !gate) || !linked) kept.add(a);
        }
        state.set("assumptions", kept);
    }

    private boolean isEstimationOnlyQuestion(JsonNode question) {
        String slot = question.path("slot").asText("");
        if (slot.isBlank()) slot = question.path("field").asText("");
        return slot.startsWith("effort_condition_") || slot.startsWith("rate_grade_");
    }

    static final int MAX_QUESTIONS_PER_VERSION = 4;
    static final int MAX_OPEN_QUESTIONS = 4;
    static final int MAX_REQUIRED_QUESTIONS_TOTAL = 8;

    /**
     * 질문 게시 한도 (AI run_coordination.questions_within_limits와 같은 규칙).
     * 요청 버전당 질문은 4개까지다. 다만 진행에 필수인 후속 질문(policy.block_level != none)은
     * 열린 질문이 4개 이하일 때 전체 8개까지 추가할 수 있다. 앞선 질문이 4칸을 모두 써서
     * 필수 확인 사항을 물을 수 없게 되어 보류를 해제할 방법이 사라지는 것을 막는다.
     * PM 회신 질문(reply-)은 분석 질문이 아니라 고객 답장에 넣을 내용을 받는 질문이라 한도에서 뺀다 (#147).
     */
    static boolean questionsWithinLimits(Map<String, JsonNode> allQuestions, List<JsonNode> allAdded) {
        if (allAdded.stream().anyMatch(q -> !"open".equals(q.path("status").asText()) || !q.path("answer").isNull())) {
            return false;
        }
        Map<String, JsonNode> newQ = new LinkedHashMap<>(allQuestions);
        newQ.keySet().removeIf(RunCoordinationService::isReplyQuestion);
        List<JsonNode> added = allAdded.stream()
                .filter(q -> !isReplyQuestion(q.path("question_id").asText())).toList();
        if (newQ.size() <= MAX_QUESTIONS_PER_VERSION) {
            return true;
        }
        long open = newQ.values().stream().filter(q -> "open".equals(q.path("status").asText("open"))).count();
        return newQ.size() <= MAX_REQUIRED_QUESTIONS_TOTAL && open <= MAX_OPEN_QUESTIONS
                && added.stream().allMatch(q -> !"none".equals(q.path("policy").path("block_level").asText("none")));
    }

    /** PM 회신 질문 ID 접두사 (AI run_coordination.REPLY_QUESTION_PREFIX와 같은 값) */
    static final String REPLY_QUESTION_PREFIX = "reply-";

    static boolean isReplyQuestion(String questionId) {
        return questionId != null && questionId.startsWith(REPLY_QUESTION_PREFIX);
    }

    private void validateQuestionPolicy(JsonNode question) {
        JsonNode policy = question.path("policy");
        if (policy.isMissingNode() || policy.isNull()) return;
        String level = policy.path("block_level").asText();
        boolean pause = Set.of("item", "run").contains(level);
        if (!"clarification-policy/1".equals(policy.path("version").asText())
                || !Set.of("none", "item", "final_review", "run").contains(level)
                || pause != question.path("blocking").asBoolean(true)
                || !Set.of("pm", "client").contains(policy.path("answer_owner").asText())
                || !policy.path("answer_owner").asText().equals(question.path("target").asText())
                || policy.path("information_need").asText().isBlank()
                || (policy.path("assumption_allowed").asBoolean(false) && !"none".equals(level))) {
            throw invalid("Invalid clarification question policy");
        }
        for (var stage : policy.path("affected_stages")) {
            if (!Set.of("agent1", "agent2", "agent3").contains(stage.asText())) throw invalid("Invalid affected stage");
        }
    }

    @Transactional
    public StateChangeReceipt requestFinalReview(UUID actorMemberId, UUID runId, RequestFinalReviewRequest request) {
        return write(actorMemberId, runId, request.operationId(), REQUEST_FINAL_REVIEW, digest(REQUEST_FINAL_REVIEW, request),
                request.expectedStateRevision(), (run, coord) -> {
                    if (run.getStatus() != RunStatus.RUNNING) {
                        throw invalid("Final review bundle is outdated");
                    }
                    validateBundle(run, coord, request.bundle(), actorMemberId);

                    OffsetDateTime now = now();
                    run.requestReview(AgentType.AGENT3, request.bundle().resultIds().get("agent3"),
                            "Final result and customer document review", "FINAL_REVIEW", now);
                    coord.update(coord.getCoordinationState(), coord.getExecutionLeases(), serialize(request.bundle()), now);

                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                }, StateChangeReceipt.class);
    }

    @Transactional
    public StateChangeReceipt finalReviewDecision(UUID actorMemberId, UUID runId, FinalReviewDecisionRequest request) {
        return write(actorMemberId, runId, request.operationId(), FINAL_REVIEW_DECISION, digest(FINAL_REVIEW_DECISION, request),
                request.expectedStateRevision(), (run, coord) -> {
                    if (run.getStatus() != RunStatus.WAITING_PM_REVIEW || coord.getReviewBundle() == null) {
                        throw invalid("Review targets an outdated bundle");
                    }
                    ReviewBundleView currentBundle = parseReviewBundle(coord.getReviewBundle());
                    if (!currentBundle.equals(request.bundle())) {
                        throw invalid("Review targets an outdated bundle");
                    }
                    validateBundle(run, coord, request.bundle(), actorMemberId);

                    OffsetDateTime now = now();
                    String reviewBundle = coord.getReviewBundle();

                    if ("approve".equalsIgnoreCase(request.decision())) {
                        authorizationGateway.assertCanApprove(actorMemberId, run.getProjectId());
                        run.setRunStatus(RunStatus.COMPLETED);
                        run.clearPendingReview(now);
                        reviewBundle = null;
                        tryCreateProposalAndApproval(run, actorMemberId);
                        if (changeRequestFacade != null) {
                            changeRequestFacade.clearNeedsReanalysis(run.getChangeRequestId());
                        }
                    } else if ("reject".equalsIgnoreCase(request.decision())) {
                        run.setRunStatus(RunStatus.RUNNING);
                        run.clearPendingReview(now);
                        reviewBundle = null;
                    } else if ("hold".equalsIgnoreCase(request.decision())) {
                        // hold: 유지
                    } else {
                        throw invalid("Invalid decision: " + request.decision());
                    }
                    run.touchRevision(now);

                    coord.update(coord.getCoordinationState(), coord.getExecutionLeases(), reviewBundle, now);

                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                }, StateChangeReceipt.class);
    }

    @Transactional
    public StateChangeReceipt reserveLlmAttempt(UUID actorMemberId, UUID runId, ReserveLlmAttemptRequest request) {
        return write(actorMemberId, runId, request.operationId(), RESERVE_LLM, digest(RESERVE_LLM, request),
                request.expectedStateRevision(), (run, coord) -> {
                    ObjectNode coordState = (ObjectNode) parse(coord.getCoordinationState());
                    if ((run.getStatus() != RunStatus.QUEUED && run.getStatus() != RunStatus.RUNNING)
                            || (!coordState.path("hold_reason").isNull() && !coordState.path("hold_reason").asText("").isBlank())) {
                        throw invalid("현재 상태에서는 모델을 호출할 수 없습니다.");
                    }
                    int llmCalls = coordState.path("llm_calls").asInt(0);
                    int segmentLlmCalls = coordState.path("segment_llm_calls").asInt(0);
                    if (llmCalls >= 80 || segmentLlmCalls >= 40) {
                        throw invalid("모델 호출 한도에 도달했습니다(구간 40회 / 요청 80회).");
                    }

                    coordState.put("llm_calls", llmCalls + 1);
                    coordState.put("segment_llm_calls", segmentLlmCalls + 1);

                    OffsetDateTime now = now();
                    run.touchRevision(now);
                    coord.update(serialize(coordState), coord.getExecutionLeases(), coord.getReviewBundle(), now);

                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                }, StateChangeReceipt.class);
    }

    @Transactional
    public StateChangeReceipt resumeRun(UUID actorMemberId, UUID runId, ResumeRunRequest request) {
        return write(actorMemberId, runId, request.operationId(), RESUME, digest(RESUME, request),
                request.expectedStateRevision(), (run, coord) -> {
                    Map<String, ExecutionLeaseView> leases = parseLeases(coord.getExecutionLeases());
                    ObjectNode coordState = (ObjectNode) parse(coord.getCoordinationState());

                    if (!leases.isEmpty() || run.getStatus() == RunStatus.COMPLETED || hasOpenBlockingQuestions(coordState)) {
                        throw invalid("미해결 질문 또는 실행 상태를 먼저 확인해 주세요.");
                    }

                    boolean hasHoldReason = !coordState.path("hold_reason").isNull() && !coordState.path("hold_reason").asText("").isBlank();
                    boolean isFailed = run.getStatus() == RunStatus.FAILED;
                    boolean isReviewHold = run.getStatus() == RunStatus.WAITING_PM_REVIEW;

                    if (!hasHoldReason && !isFailed && !isReviewHold) {
                        throw invalid("재개할 보류 또는 실패 상태가 없습니다.");
                    }

                    if (coordState.path("llm_calls").asInt(0) >= 80) {
                        throw invalid("요청 전체 호출 한도에 도달했습니다. 새 요청으로 검토해 주세요.");
                    }

                    OffsetDateTime now = now();
                    run.setRunStatus(RunStatus.RUNNING);
                    run.clearPendingReview(now);
                    run.touchRevision(now);

                    coordState.putNull("hold_reason");
                    coordState.put("segment_steps", 0);
                    coordState.put("segment_llm_calls", 0);

                    coord.update(serialize(coordState), coord.getExecutionLeases(), null, now);

                    continuationStore.request(runId, actorMemberId);
                    return new StateChangeReceipt(runId, request.operationId(), run.getStateRevision(),
                            run.getStatus(), null, null, false);
                }, StateChangeReceipt.class);
    }

    /**
     * PM의 'AI 재분석': 1차 결과(항목·범위 판단)는 그대로 두고, 그 뒤 PM이 바꾼 내용(답변·판단 등)을 반영해
     * 영향 산정·문서 초안부터 다시 만든다. 확정(COMPLETED)된 분석과 실행 중인 분석은 재분석하지 않는다.
     */
    @Transactional
    public StateChangeReceipt reanalyze(UUID actorMemberId, UUID runId, long expectedStateRevision, String operationId) {
        return reanalyze(actorMemberId, runId, expectedStateRevision, operationId, Map.of());
    }

    /**
     * pmJudgments: 검토 버전 요청 항목 ID → PM이 확정한 범위 판단(in_scope·out_of_scope·unclear).
     * 총괄 항목 ID로 바꿔 조율 상태(pm_judgments)에 넣으면, 영향 산정이 AI 범위 판단보다 이 판단을 우선한다.
     */
    @Transactional
    public StateChangeReceipt reanalyze(UUID actorMemberId, UUID runId, long expectedStateRevision, String operationId,
                                        Map<UUID, String> pmJudgments) {
        return reanalyze(actorMemberId, runId, expectedStateRevision, operationId, pmJudgments, null);
    }

    /**
     * conditionalItemIds: 확인 질문(confirmation) 중 out_of_scope + 검증된 근거가 있는 항목을
     * 별도 유상 공수·비용 산정(Agent 3) 대상으로 전환할 항목 ID 목록(실행 항목 ID 또는 검토 항목 UUID).
     */
    @Transactional
    public StateChangeReceipt reanalyze(UUID actorMemberId, UUID runId, long expectedStateRevision, String operationId,
                                        Map<UUID, String> pmJudgments, List<String> conditionalItemIds) {
        Map<String, Object> digestInput = new LinkedHashMap<>();
        digestInput.put("expectedStateRevision", expectedStateRevision);
        digestInput.put("operationId", operationId);
        if (conditionalItemIds != null) {
            digestInput.put("conditionalItemIds", conditionalItemIds);
        }
        return write(actorMemberId, runId, operationId, REANALYZE, digest(REANALYZE, digestInput),
                expectedStateRevision, (run, coord) -> {
                    Map<String, ExecutionLeaseView> leases = parseLeases(coord.getExecutionLeases());
                    OffsetDateTime now = now();
                    boolean executing = leases.values().stream().anyMatch(lease -> lease.expiresAt().isAfter(now));
                    if (run.getStatus() == RunStatus.COMPLETED) {
                        boolean notRequiredSwitch = false;
                        if (conditionalItemIds != null && run.agent(AgentType.AGENT3).getCurrentResultId() != null) {
                            String a3Status = results.findByRunIdAndResultId(run.getRunId(), run.agent(AgentType.AGENT3).getCurrentResultId())
                                    .map(RunResult::getResultPayload)
                                    .map(this::parse)
                                    .map(node -> node.path("status").asText(""))
                                    .orElse("");
                            notRequiredSwitch = "NOT_REQUIRED".equalsIgnoreCase(a3Status);
                        }
                        if (!notRequiredSwitch) {
                            throw invalid("최종 승인된 분석은 재분석할 수 없습니다.");
                        }
                    }
                    if (executing) {
                        throw invalid("AI 분석이 진행 중입니다. 끝난 뒤 다시 시도해 주세요.");
                    }
                    boolean hasImpact = run.agent(AgentType.AGENT3).getCurrentResultId() != null;
                    boolean hasScopeResults = List.of(AgentType.AGENT1, AgentType.AGENT2).stream().allMatch(type ->
                            run.agent(type).getStatus() == AgentStatus.COMPLETED
                                    && run.agent(type).getCurrentResultId() != null && !run.agent(type).isStale());
                    ObjectNode coordState = (ObjectNode) parse(coord.getCoordinationState());
                    boolean hasClarificationOrJudgment = !pmJudgments.isEmpty()
                            || !coordState.path("pm_judgments").isEmpty()
                            || !coordState.path("answers").isEmpty();
                    if (conditionalItemIds == null && !hasImpact && (!hasScopeResults || !hasClarificationOrJudgment)) {
                        throw invalid("요청·범위 분석과 담당자 판단을 먼저 확인해 주세요.");
                    }
                    if (conditionalItemIds != null && !hasScopeResults) {
                        throw invalid("요청·범위 분석이 완료된 상태에서만 별도 유상 산정으로 전환할 수 있습니다.");
                    }
                    // 초안이 실제 있을 때만 표시한다. 첫 산정에서는 필요한 질문을 그대로 확인한다.
                    if (hasImpact) coordState.put("draft_ready", true);
                    ObjectNode judgments = (pmJudgments.isEmpty() && coordState.path("pm_judgments").isObject())
                            ? (ObjectNode) coordState.path("pm_judgments")
                            : coordState.putObject("pm_judgments");
                    CurrentReviewItems current = (changeRequestFacade != null && (!pmJudgments.isEmpty() || conditionalItemIds != null))
                            ? changeRequestFacade.getCurrentReviewItems(run.getChangeRequestId())
                            : null;
                    UUID reviewVersionId = current == null ? null : current.reviewVersionId();
                    if (!pmJudgments.isEmpty() && reviewVersionId != null) {
                        Map<String, String> runToReview = runItemToReviewItemIds(run, reviewVersionId);
                        runToReview.forEach((runItemId, requestItemId) -> {
                            String label = pmJudgments.get(UUID.fromString(requestItemId));
                            if (label != null) {
                                judgments.put(runItemId, label);
                            }
                        });
                    }
                    if (conditionalItemIds != null) {
                        List<String> resolvedConditional = resolveAndValidateConditionalItemIds(
                                run, reviewVersionId, conditionalItemIds, judgments);
                        ArrayNode conditionalNode = coordState.putArray("conditional_item_ids");
                        resolvedConditional.forEach(conditionalNode::add);
                    }
                    run.markAgentStale(AgentType.AGENT3);
                    run.setRunStatus(RunStatus.RUNNING);
                    run.clearPendingReview(now);
                    run.touchRevision(now);
                    coordState.putNull("hold_reason");
                    coordState.put("segment_steps", 0);
                    coordState.put("segment_llm_calls", 0);
                    coord.update(serialize(coordState), coord.getExecutionLeases(), null, now);
                    continuationStore.request(runId, actorMemberId);
                    return new StateChangeReceipt(runId, operationId, run.getStateRevision(),
                            run.getStatus(), null, null, false);
                }, StateChangeReceipt.class);
    }

    // --- Helper Methods ---

    private void validateLease(AnalysisRun run, AgentType type, String token, ExecutionLeaseView lease, OffsetDateTime now) {
        if (lease == null || !lease.token().equals(token) || !lease.expiresAt().isAfter(now)
                || run.agent(type).getStatus() != AgentStatus.RUNNING) {
            throw invalid("Execution token expired or replaced");
        }
        List<String> currentUpstream = type.prerequisites().stream().map(p -> run.agent(p).getCurrentResultId()).toList();
        if (!lease.upstreamResultIds().equals(currentUpstream)) {
            throw invalid("Upstream changed during execution");
        }
    }

    private void validateBundle(AnalysisRun run, RunCoordination coord, ReviewBundleView bundle, UUID actorMemberId) {
        Map<String, ExecutionLeaseView> leases = parseLeases(coord.getExecutionLeases());
        if (!leases.isEmpty() || run.getAgents().stream().anyMatch(a -> a.getStatus() != AgentStatus.COMPLETED || a.isStale())) {
            throw invalid("Final review requires current completed results");
        }
        ObjectNode coordState = (ObjectNode) parse(coord.getCoordinationState());
        if (hasOpenBlockingQuestions(coordState)) {
            throw invalid("Unanswered blocking questions");
        }
        for (var q : coordState.path("questions")) {
            String level = q.path("policy").path("block_level").asText("none");
            if (!"none".equals(level) && (!"resolved".equals(q.path("status").asText())
                    || "unknown".equals(q.path("disposition").asText()))) {
                throw invalid("Unconfirmed clarification prevents final review");
            }
        }
        for (var assumption : coordState.path("assumptions")) {
            String slot = assumption.path("slot").asText();
            if (slot.startsWith("gate:DEFER:item:") || slot.startsWith("gate:DEFER:final_review:")
                    || slot.startsWith("gate:DEFER:run:") || slot.startsWith("gate:ASK:final_review:")) {
                throw invalid("Deferred clarification prevents final review");
            }
        }
        for (AgentType type : AgentType.values()) {
            if (!run.agent(type).getCurrentResultId().equals(bundle.resultIds().get(type.wire()))) {
                throw invalid("Bundle result_ids do not match current results");
            }
        }

        String a3ResultId = bundle.resultIds().get("agent3");
        RunResult a3Result = results.findByRunIdAndResultId(run.getRunId(), a3ResultId)
                .orElseThrow(() -> invalid("Agent 3 result not found"));

        JsonNode a3Payload = parse(a3Result.getResultPayload());
        String status = a3Payload.path("status").asText("");
        for (var estimate : a3Payload.path("estimates")) {
            if ("not_estimable".equals(estimate.path("status").asText())) throw invalid("미산정 항목이 남아 최종 견적을 확정할 수 없습니다.");
        }
        if (!"IMPACT_DRAFT_READY".equals(status) && !"NOT_REQUIRED".equals(status)) {
            throw invalid("Agent 3 still requires input");
        }

        JsonNode needs = a3Payload.path("needs");
        if (needs.isArray()) {
            for (JsonNode need : needs) {
                if (need.path("blocking").asBoolean(false)) {
                    throw invalid("Agent 3 still requires input");
                }
            }
        }

        JsonNode documents = a3Payload.path("documents");
        if (!documents.isObject() || documents.isEmpty()) {
            throw invalid("Final review requires a customer document draft");
        }
        boolean hasBody = false;
        Iterator<JsonNode> it = documents.elements();
        while (it.hasNext()) {
            JsonNode doc = it.next();
            if (!doc.path("body").asText("").trim().isEmpty()) {
                hasBody = true;
                break;
            }
        }
        if (!hasBody) {
            throw invalid("Final review requires a customer document draft");
        }

        if (changeRequestFacade != null && estimateFacade != null
                && !"NOT_REQUIRED".equals(status)) {
            CurrentReviewItems current = changeRequestFacade.getCurrentReviewItems(run.getChangeRequestId());
            if (current != null && current.reviewVersionId() != null) {
                estimateFacade.assertMatchesAgent3(current.reviewVersionId(),
                        withReviewItemIds(run, current.reviewVersionId(), a3Payload), actorMemberId);
            }
        }

        String computedFingerprint = payloadFingerprint(documents);
        if (!computedFingerprint.equals(bundle.documentFingerprint())) {
            throw invalid("Document fingerprint mismatch");
        }
    }

    private boolean hasOpenBlockingQuestions(JsonNode coordState) {
        JsonNode questions = coordState.path("questions");
        if (questions.isArray()) {
            for (JsonNode q : questions) {
                if (q.path("blocking").asBoolean(true) && "open".equals(q.path("status").asText("open"))) {
                    return true;
                }
            }
        }
        return false;
    }

    public String payloadFingerprint(JsonNode payload) {
        try {
            JsonNode copy = payload.deepCopy();
            if (copy.isObject()) {
                ((ObjectNode) copy).remove("meta");
            }
            Object obj = canonicalMapper.treeToValue(copy, Object.class);
            String json = canonicalMapper.writeValueAsString(obj);
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("Fingerprint calculation failed", e);
        }
    }

    private <T> T write(UUID actorMemberId, UUID runId, String operationId, String type, String digest,
                        long expectedRevision, java.util.function.BiFunction<AnalysisRun, RunCoordination, T> apply,
                        Class<T> receiptClass) {
        AnalysisRun run = runs.findForUpdate(runId)
                .orElseThrow(() -> new RunStateException(RunErrorCode.NOT_FOUND, "Run을 찾을 수 없습니다: " + runId));
        authorizationGateway.assertProjectAccess(actorMemberId, run.getProjectId());

        var existing = operations.findByRunIdAndOperationId(runId, operationId);
        if (existing.isPresent()) {
            RunOperation op = existing.get();
            if (!op.getRequestDigest().equals(digest)) {
                throw new RunStateException(RunErrorCode.OPERATION_CONFLICT,
                        "같은 operation_id가 다른 요청에 사용되었습니다: " + operationId);
            }
            return readReceipt(op.getReceipt(), receiptClass);
        }

        run.requireRevision(expectedRevision);

        OffsetDateTime now = now();
        RunCoordination coord = coordinations.findByRunId(runId).orElseGet(() ->
                coordinations.saveAndFlush(RunCoordination.of(runId, serialize(defaultCoordinationState()), "{}", null, now)));

        T receipt = apply.apply(run, coord);
        operations.save(RunOperation.of(runId, operationId, type, digest, serialize(receipt), now));
        runs.flush();
        coordinations.flush();
        return receipt;
    }

    private void requirePayloadSize(String payload) {
        if (payload.getBytes(StandardCharsets.UTF_8).length > properties.maxPayloadBytes()) {
            throw new RunStateException(RunErrorCode.PAYLOAD_TOO_LARGE,
                    "payload가 " + properties.maxPayloadBytes() + " bytes를 넘었습니다.");
        }
    }

    private JsonNode defaultCoordinationState() {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("contract_version", "run-coordination/1");
        node.putArray("questions");
        node.putObject("quote_links");
        node.putArray("conditional_item_ids");
        node.putNull("quote_source_result_id");
        node.putObject("research_attempts");
        node.put("llm_calls", 0);
        node.put("segment_llm_calls", 0);
        node.put("segment_steps", 0);
        node.putArray("answers");
        node.putNull("hold_reason");
        return node;
    }

    private Map<String, ExecutionLeaseView> parseLeases(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, ExecutionLeaseView>>() {});
        } catch (JsonProcessingException e) {
            return new LinkedHashMap<>();
        }
    }

    private ReviewBundleView parseReviewBundle(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, ReviewBundleView.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private Map<String, JsonNode> mapQuestions(JsonNode questions) {
        Map<String, JsonNode> map = new LinkedHashMap<>();
        if (questions.isArray()) {
            for (JsonNode q : questions) {
                map.put(q.path("question_id").asText(), q);
            }
        }
        return map;
    }

    private JsonNode stripNulls(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isObject()) {
            ObjectNode cleanNode = canonicalMapper.createObjectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                JsonNode val = entry.getValue();
                if (val != null && !val.isNull()) {
                    JsonNode cleaned = stripNulls(val);
                    if (cleaned != null) {
                        cleanNode.set(entry.getKey(), cleaned);
                    }
                }
            }
            return cleanNode;
        }
        if (node.isArray()) {
            ArrayNode cleanArray = canonicalMapper.createArrayNode();
            for (JsonNode elem : node) {
                if (elem != null && !elem.isNull()) {
                    JsonNode cleaned = stripNulls(elem);
                    if (cleaned != null) {
                        cleanArray.add(cleaned);
                    }
                }
            }
            return cleanArray;
        }
        return node;
    }

    private String canonicalJson(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return "null";
        try {
            JsonNode cleaned = stripNulls(node);
            if (cleaned == null) return "null";
            Object obj = canonicalMapper.treeToValue(cleaned, Object.class);
            return canonicalMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return node.toString();
        }
    }

    private String canonicalArrayOrEmpty(JsonNode node) {
        return canonicalJson(node != null && node.isArray() ? node : objectMapper.createArrayNode());
    }

    private List<String> resolveAndValidateConditionalItemIds(
            AnalysisRun run, UUID reviewVersionId, List<String> requestedIds, ObjectNode judgments) {
        if (requestedIds.isEmpty()) {
            throw invalid("유상 공수·비용 산정으로 전환할 항목을 선택해 주세요.");
        }
        JsonNode a1Payload = parse(results.findByRunIdAndResultId(run.getRunId(), run.agent(AgentType.AGENT1).getCurrentResultId())
                .map(RunResult::getResultPayload).orElse("{}"));
        JsonNode a2Payload = parse(results.findByRunIdAndResultId(run.getRunId(), run.agent(AgentType.AGENT2).getCurrentResultId())
                .map(RunResult::getResultPayload).orElse("{}"));
        Map<String, JsonNode> itemsById = new LinkedHashMap<>();
        for (JsonNode item : a1Payload.path("items")) {
            String itemId = item.path("item_id").asText("");
            if (!itemId.isBlank()) {
                itemsById.put(itemId, item);
            }
        }
        Map<String, JsonNode> assessmentsById = new LinkedHashMap<>();
        for (JsonNode assessment : a2Payload.path("assessments")) {
            String itemId = assessment.path("item_id").asText("");
            if (!itemId.isBlank()) {
                assessmentsById.put(itemId, assessment);
            }
        }
        Map<String, String> reviewToRun = new HashMap<>();
        if (changeRequestFacade != null && reviewVersionId != null) {
            runItemToReviewItemIds(run, reviewVersionId).forEach((runKey, reqVal) -> reviewToRun.put(reqVal, runKey));
        }
        Set<String> resolved = new java.util.LinkedHashSet<>();
        for (String rawId : requestedIds) {
            String id = rawId == null ? "" : rawId.trim();
            String runItemId = itemsById.containsKey(id) ? id : reviewToRun.get(id);
            if (id.isEmpty() || runItemId == null || !itemsById.containsKey(runItemId)) {
                throw invalid("조건부 산정 대상 항목을 찾을 수 없습니다: " + id);
            }
            if (!"confirmation".equals(itemsById.get(runItemId).path("intent").asText(""))) {
                throw invalid("확인 질문(confirmation) 항목만 별도 유상 산정으로 전환할 수 있습니다.");
            }
            JsonNode assessment = assessmentsById.get(runItemId);
            String pmLabel = judgments != null ? judgments.path(runItemId).asText("") : "";
            String effectiveLabel = !pmLabel.isBlank() ? pmLabel
                    : (assessment != null ? assessment.path("label").asText("") : "");
            if (!"out_of_scope".equalsIgnoreCase(effectiveLabel)) {
                throw invalid("계약 범위 외(out_of_scope)로 판단된 항목만 별도 유상 산정으로 전환할 수 있습니다.");
            }
            boolean hasVerifiedEvidence = false;
            if (assessment != null) {
                for (JsonNode ev : assessment.path("evidence")) {
                    if (ev.path("verified").asBoolean(false)) {
                        hasVerifiedEvidence = true;
                        break;
                    }
                }
            }
            if (!hasVerifiedEvidence) {
                throw invalid("검증된 근거가 있는 항목만 별도 유상 산정으로 전환할 수 있습니다.");
            }
            resolved.add(runItemId);
        }
        return List.copyOf(resolved);
    }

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

    private String serialize(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON 직렬화 실패", e);
        }
    }

    private JsonNode parse(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON 파싱 실패", e);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T readReceipt(String json, Class<T> clazz) {
        try {
            if (clazz.equals(ExecutionReceiptView.class)) {
                ExecutionReceiptView r = objectMapper.readValue(json, ExecutionReceiptView.class);
                return (T) new ExecutionReceiptView(r.runId(), r.operationId(), r.stateRevision(),
                        r.status(), r.resultId(), r.resultRevision(), true, r.executionToken());
            }
            StateChangeReceipt r = objectMapper.readValue(json, StateChangeReceipt.class);
            return (T) r.asReplay();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("영속 영수증 파싱 실패", e);
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    /**
     * 총괄 오케스트레이션의 Agent 1 항목을 현재 검토 버전(초안)의 요청 항목으로 등록한다.
     * '요청 분석 및 근거' 경로와 같은 변환·저장을 써서, 이후 견적 동기화·항목 판단·최종 승인이 같은 항목을 본다.
     * 검토 버전이 없거나 이미 확정된 경우에는 건너뛴다.
     */
    private void trySyncRequestItems(AnalysisRun run, JsonNode agent1Output, UUID actorMemberId) {
        if (changeRequestFacade == null || agent1Output == null) {
            return;
        }
        CurrentReviewItems cr = changeRequestFacade.getCurrentReviewItems(run.getChangeRequestId());
        if (cr == null || cr.reviewVersionId() == null) {
            return;
        }
        var draft = changeRequestFacade.findDraftReview(cr.reviewVersionId()).orElse(null);
        if (draft == null) {
            return;
        }
        Agent1Response response;
        try {
            response = objectMapper.treeToValue(agent1Output, Agent1Response.class);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            return;
        }
        var source = changeRequestFacade.getLatestSourceContext(run.getChangeRequestId());
        var items = AiAnalysisFacade.toRequestItems(response, source);
        if (items.isEmpty()) {
            return;
        }
        changeRequestFacade.saveRunRequestItems(cr.projectId(), run.getChangeRequestId(), cr.reviewVersionId(),
                actorMemberId, new SaveRequestItemsRequest(draft.itemRevision(), "총괄 Agent 1 요청 구조화 반영", items));
    }

    private void trySyncEstimateLines(AnalysisRun run, JsonNode agent3Output, UUID actorMemberId) {
        if (changeRequestFacade == null || estimateFacade == null) {
            return;
        }
        CurrentReviewItems cr = changeRequestFacade.getCurrentReviewItems(run.getChangeRequestId());
        if (cr != null && cr.reviewVersionId() != null) {
            estimateFacade.syncEstimateLines(cr.reviewVersionId(), withReviewItemIds(run, cr.reviewVersionId(), agent3Output),
                    actorMemberId);
        }
    }

    /**
     * Agent 3 결과의 item_ids(총괄 항목 ID)를 검토 버전 요청 항목 ID로 바꾼다.
     * 총괄 항목은 Agent 1 결과로 검토 버전에 등록되므로, 항목 유형·내용이 같은 요청 항목과 짝짓는다
     * (저장 순서는 조회 순서와 다를 수 있어 순서로 맞추지 않는다). 짝이 없는 ID는 그대로 둔다.
     */
    JsonNode withReviewItemIds(AnalysisRun run, UUID reviewVersionId, JsonNode agent3Output) {
        if (agent3Output == null) {
            return agent3Output;
        }
        Map<String, String> ids = runItemToReviewItemIds(run, reviewVersionId);
        if (ids.isEmpty()) {
            return agent3Output;
        }
        JsonNode copy = agent3Output.deepCopy();
        replaceItemIds(copy, ids);
        return copy;
    }

    /**
     * 총괄 항목 ID → 검토 버전 요청 항목 ID. 총괄 Agent 1 항목은 검토 버전에 등록되므로 항목 유형·내용이 같은 요청 항목과
     * 짝짓는다(저장 순서는 조회 순서와 다를 수 있어 순서로 맞추지 않는다). 짝이 없으면 빠진다.
     */
    Map<String, String> runItemToReviewItemIds(AnalysisRun run, UUID reviewVersionId) {
        String a1ResultId = run.agent(AgentType.AGENT1).getCurrentResultId();
        if (a1ResultId == null || reviewVersionId == null) {
            return Map.of();
        }
        Agent1Response a1;
        try {
            a1 = objectMapper.treeToValue(parse(results.findByRunIdAndResultId(run.getRunId(), a1ResultId)
                    .map(RunResult::getResultPayload).orElse("{}")), Agent1Response.class);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            return Map.of();
        }
        if (a1.items() == null || a1.items().isEmpty()) {
            return Map.of();
        }
        List<com.weave.changerequest.dto.ReviewItemsResponse.Item> remaining =
                new ArrayList<>(changeRequestFacade.getReviewItems(reviewVersionId).items());
        Map<String, String> ids = new HashMap<>();
        for (Agent1Response.ItemDto item : a1.items()) {
            if (item.itemId() == null || item.text() == null || item.text().isBlank()) {
                continue;
            }
            String type = item.itemType() == null || item.itemType().isBlank() ? "function" : item.itemType().trim().toLowerCase();
            String content = item.text().trim();
            for (var it = remaining.iterator(); it.hasNext(); ) {
                var candidate = it.next();
                if (content.equals(candidate.content()) && type.equalsIgnoreCase(candidate.itemType())) {
                    ids.put(item.itemId(), candidate.requestItemId().toString());
                    it.remove();
                    break;
                }
            }
        }
        return ids;
    }

    private static void replaceItemIds(JsonNode node, Map<String, String> ids) {
        if (node instanceof ObjectNode object) {
            object.fields().forEachRemaining(entry -> {
                if ("item_ids".equals(entry.getKey()) && entry.getValue() instanceof ArrayNode array) {
                    for (int i = 0; i < array.size(); i++) {
                        String mapped = ids.get(array.get(i).asText());
                        if (mapped != null) {
                            array.set(i, array.textNode(mapped));
                        }
                    }
                } else {
                    replaceItemIds(entry.getValue(), ids);
                }
            });
        } else if (node instanceof ArrayNode array) {
            array.forEach(child -> replaceItemIds(child, ids));
        }
    }

    private void tryCreateProposalAndApproval(AnalysisRun run, UUID actorMemberId) {
        if (changeRequestFacade == null || estimateFacade == null || agreementFacade == null) {
            return;
        }
        AnalysisRunAgent a3Agent = run.agent(AgentType.AGENT3);
        if (a3Agent == null || a3Agent.getCurrentResultId() == null) {
            throw invalid("Agent 3의 실행 결과가 없습니다.");
        }
        RunResult a3Result = results.findByRunIdAndResultId(run.getRunId(), a3Agent.getCurrentResultId())
                .orElseThrow(() -> invalid("Agent 3 결과 데이터를 찾을 수 없습니다."));

        JsonNode a3Node = parse(a3Result.getResultPayload());

        // 1. 변경 협의 불필요(NOT_REQUIRED) 상태는 협의안/내부승인 없이 승인 완료
        String a3Status = a3Node.path("status").asText("");
        if ("NOT_REQUIRED".equalsIgnoreCase(a3Status)) {
            return;
        }

        String proposalText = a3Node.path("documents").path("agreement").path("body").asText("");
        if (proposalText.isBlank()) {
            proposalText = a3Node.path("draft").path("summary").asText("");
        }
        if (proposalText.isBlank()) {
            // 2. 단순 질의 답변/범위 확인 회신(scope_reply)인 경우 협의안 없이 승인 완료
            if (a3Node.path("documents").hasNonNull("scope_reply")) {
                return;
            }
            throw invalid("Agent 3의 협의안 초안 내용이 없습니다.");
        }

        CurrentReviewItems cr = changeRequestFacade.getCurrentReviewItems(run.getChangeRequestId());
        if (cr == null || cr.reviewVersionId() == null) {
            throw invalid("연결된 검토 버전을 찾을 수 없습니다.");
        }

        // 3. 실제 DB에 저장된 산정 라인(PM 수동 수정 반영분)의 합산 금액을 최우선 적용
        BigDecimal totalProposedAmount = BigDecimal.ZERO;
        boolean hasEstimateLines = false;
        com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse summary = null;
        try {
            summary = estimateFacade.getEstimateSummary(cr.reviewVersionId(), actorMemberId);
            if (summary != null && summary.totalPrice() != null && summary.lines() != null && !summary.lines().isEmpty()) {
                // 협의안 금액 = 계산식 v1 공급가액(VAT 별도). 계산 스냅샷이 없을 때만 기존 인건비 합계를 쓴다.
                totalProposedAmount = summary.supplyAmount() != null ? summary.supplyAmount() : summary.totalPrice();
                hasEstimateLines = true;
            }
        } catch (Exception e) {
            throw invalid("견적 라인 집계 조회 실패: " + e.getMessage());
        }

        if (hasEstimateLines && summary != null) {
            estimateFacade.assertCalculationApprovable(cr.reviewVersionId());
            estimateFacade.assertMatchesAgent3(cr.reviewVersionId(), withReviewItemIds(run, cr.reviewVersionId(), a3Node),
                    actorMemberId);
        } else {
            // DB에 라인이 없으면 Agent 3 페이로드에서 금액 합산
            boolean anyEstimable = false;
            boolean hasNotEstimable = false;

            JsonNode estimatesNode = a3Node.path("estimates");
            if (estimatesNode.isArray() && !estimatesNode.isEmpty()) {
                for (JsonNode estNode : estimatesNode) {
                    String estStatus = estNode.path("status").asText("");
                    if ("not_estimable".equalsIgnoreCase(estStatus)) {
                        hasNotEstimable = true;
                        continue;
                    }
                    JsonNode totalsNode = estNode.path("totals");
                    if (totalsNode.hasNonNull("price")) {
                        totalProposedAmount = totalProposedAmount.add(BigDecimal.valueOf(totalsNode.path("price").asDouble()));
                        anyEstimable = true;
                    }
                }
            }

            if (!anyEstimable && hasNotEstimable) {
                throw invalid("영향 산정이 완료되지 않아(미산정) 협의안을 생성할 수 없습니다.");
            }
        }

        // 최종 검토 승인은 내부 승인 요청과 같은 확정 행위다. 협의안은 동결된 검토 버전에서만 만들 수 있으므로
        // 여기서 동결한다(이미 동결돼 있으면 그대로). 같은 트랜잭션이라 협의안 생성이 실패하면 동결도 취소된다.
        var reviewItems = changeRequestFacade.getReviewItems(cr.reviewVersionId());
        changeRequestFacade.freezeReviewVersion(run.getProjectId(), run.getChangeRequestId(), cr.reviewVersionId(),
                reviewItems.itemRevision(), reviewItems.questionRevision(), actorMemberId);

        var detail = changeRequestFacade.getDetailForMember(run.getProjectId(), run.getChangeRequestId(), actorMemberId);
        String defaultTitle = (detail != null && detail.title() != null && !detail.title().isBlank())
                ? detail.title().strip()
                : "변경 견적서";
        String defaultRecipient = "";
        if (detail != null && detail.sources() != null) {
            defaultRecipient = detail.sources().stream()
                    .map(s -> s.requester() != null && !s.requester().isBlank() ? s.requester().strip() : "")
                    .filter(r -> !r.isBlank())
                    .findFirst()
                    .orElse("");
        }
        if (defaultRecipient.isBlank()) {
            defaultRecipient = "고객사 담당자";
        }
        String defaultDeliveryImpact = a3Node.path("documents").path("agreement").path("delivery_impact").asText("");
        if (defaultDeliveryImpact.isBlank()) {
            defaultDeliveryImpact = a3Node.path("draft").path("schedule_impact").asText("");
        }
        if (defaultDeliveryImpact.isBlank()) {
            defaultDeliveryImpact = "산정 결과 기준 일정 협의";
        }
        var defaultDetails = new com.weave.agreement.dto.AgreementDtos.RegistrationDetails(
                defaultTitle.length() > 300 ? defaultTitle.substring(0, 300) : defaultTitle,
                defaultRecipient.length() > 500 ? defaultRecipient.substring(0, 500) : defaultRecipient,
                java.time.LocalDate.now(com.weave.global.util.BusinessTime.BUSINESS_ZONE).plusDays(14),
                defaultDeliveryImpact.length() > 1000 ? defaultDeliveryImpact.substring(0, 1000) : defaultDeliveryImpact
        );

        String snapshotHash = (hasEstimateLines && summary != null && summary.pricing() != null
                && summary.pricing().hasNonNull("input_hash"))
                ? summary.pricing().path("input_hash").asText()
                : a3Node.path("pricing").path("input_hash").asText(null);
        ProposalResponse proposal = agreementFacade.createProposalVersion(
                new ProposalCreateRequest(cr.reviewVersionId(), proposalText, totalProposedAmount, "KRW",
                        snapshotHash, defaultDetails),
                actorMemberId
        );

        if (proposal != null) {
            // 견적 v1은 초안(DRAFT) 상태로만 생성하고, 수신자·유효기간 입력 후 별도 내부 확인·승인을 거친다.
            estimateFacade.confirmEstimateLines(cr.reviewVersionId(), actorMemberId);
        }
    }

    /** PM edits use the existing Run and immutable result revision; no extra execution API. */
    @Transactional
    public void applyEstimateEdit(UUID reviewVersionId, UUID actorMemberId, String reason) {
        applyEstimateEdit(reviewVersionId, actorMemberId, reason, null, false);
    }

    @Transactional
    public void applyEstimateEdit(UUID reviewVersionId, UUID actorMemberId, String reason, String expectedInputHash) {
        applyEstimateEdit(reviewVersionId, actorMemberId, reason, expectedInputHash, false);
    }

    @Transactional
    public void applyEstimateEdit(UUID reviewVersionId, UUID actorMemberId, String reason,
                                  String expectedInputHash, boolean pricingOnly) {
        var review = changeRequestFacade.getReviewContext(reviewVersionId);
        AnalysisRun found = runs.findByChangeRequestId(review.changeRequestId()).orElse(null);
        if (found == null) return; // a standalone estimate has no orchestration to resume
        AnalysisRun run = runs.findForUpdate(found.getRunId()).orElseThrow();
        authorizationGateway.assertProjectAccess(actorMemberId, run.getProjectId());
        if (run.getStatus() == RunStatus.COMPLETED) throw invalid("완료된 Run의 산정은 새 검토 버전에서 수정해주세요.");
        var currentReview = changeRequestFacade.getCurrentReviewItems(run.getChangeRequestId());
        if (!run.getProjectId().equals(review.projectId()) || currentReview == null
                || !reviewVersionId.equals(currentReview.reviewVersionId()) || run.agent(AgentType.AGENT3).isStale()) {
            throw invalid("현재 검토 버전의 최신 산정만 수정할 수 있습니다.");
        }
        String previousId = run.agent(AgentType.AGENT3).getCurrentResultId();
        if (previousId == null) return; // A failed first analysis may still save a PM manual draft/calculation.
        // No artificial Agent result is manufactured; Supervisor must retry its failed stage before final review.
        RunCoordination coord = coordinations.findByRunId(run.getRunId()).orElseThrow();
        if (!parseLeases(coord.getExecutionLeases()).isEmpty()) throw invalid("Agent 실행이 끝난 후 수정해주세요.");
        RunResult previous = results.findByRunIdAndResultId(run.getRunId(), previousId).orElseThrow();
        ObjectNode output = (ObjectNode) parse(previous.getResultPayload()).deepCopy();
        if (expectedInputHash != null && output.path("pricing").isObject()
                && !expectedInputHash.equals(output.path("pricing").path("input_hash").asText())) {
            throw invalid("계산 입력이 변경되었습니다. 최신 결과에서 다시 수정해주세요.");
        }
        var summary = estimateFacade.getEstimateSummary(reviewVersionId, actorMemberId);
        if (pricingOnly) {
            if (summary != null && summary.pricing() != null && summary.pricing().isObject()) {
                output.set("pricing", summary.pricing().deepCopy());
                output.put("contract_version", "agent3-run/2");
            }
        } else {
            JsonNode estimates = output.path("estimates");
            if (!estimates.isArray() || estimates.isEmpty()) throw invalid("수정할 산정 그룹이 없습니다.");
            // Agent 3 item_ids는 총괄 항목 ID라 견적 라인의 요청 항목 ID와 맞추려면 검토 버전 ID로 바꿔 비교한다.
            JsonNode reviewEstimates = withReviewItemIds(run, reviewVersionId, output).path("estimates");
            Map<Integer, List<com.weave.estimate.dto.EstimateDtos.EstimateLineResponse>> groups = new LinkedHashMap<>();
            for (var line : summary.lines()) {
                List<Integer> matches = new ArrayList<>();
                for (int i = 0; i < estimates.size(); i++) {
                    Set<String> ids = new java.util.HashSet<>();
                    reviewEstimates.get(i).path("item_ids").forEach(id -> ids.add(id.asText()));
                    if (line.itemIds().stream().allMatch(id -> ids.contains(id.toString()))) matches.add(i);
                }
                if (matches.size() != 1) throw invalid("공유 작업의 산정 그룹 연결을 확인해주세요.");
                groups.computeIfAbsent(matches.get(0), key -> new ArrayList<>()).add(line);
            }
            for (int i = 0; i < estimates.size(); i++) {
                ObjectNode estimate = (ObjectNode) estimates.get(i);
                var lines = groups.get(i);
                if (lines == null || lines.isEmpty()) throw invalid("산정 그룹의 작업이 누락되었습니다.");
                Map<String, JsonNode> priorLinesByKey = new LinkedHashMap<>();
                for (JsonNode prior : estimate.path("lines")) {
                    priorLinesByKey.putIfAbsent(prior.path("task").asText("") + "::" + prior.path("role").asText(""), prior);
                }
                var rows = estimate.putArray("lines");
                BigDecimal md = BigDecimal.ZERO, cost = BigDecimal.ZERO, price = BigDecimal.ZERO;
                ObjectNode byRole = objectMapper.createObjectNode();
                for (var line : lines) {
                    ObjectNode row = rows.addObject();
                    row.put("task", line.task()); row.put("role", line.jobRoleCode()); row.put("md", line.estimatedMd()); row.put("billable", !Boolean.FALSE.equals(line.billable()));
                    row.put("assumption", line.assumptions() == null ? "" : line.assumptions());
                    if (line.roleRateId() != null) row.put("role_rate_id", line.roleRateId().toString());
                    if (line.effortRule() != null) row.set("effort_rule", objectMapper.valueToTree(line.effortRule()));
                    if (line.sharedWorkKey() != null) row.put("shared_work_key", line.sharedWorkKey());
                    JsonNode prior = priorLinesByKey.get(line.task() + "::" + line.jobRoleCode());
                    if (prior != null) {
                        if (prior.hasNonNull("schedule_hint")) row.set("schedule_hint", prior.get("schedule_hint").deepCopy());
                        if (prior.hasNonNull("effort_prediction")) row.set("effort_prediction", prior.get("effort_prediction").deepCopy());
                    }
                    var linked = row.putArray("item_ids"); line.itemIds().forEach(id -> linked.add(id.toString()));
                    md = md.add(line.estimatedMd());
                    cost = cost.add(line.estimatedMd().multiply(line.internalRateSnapshot()));
                    price = price.add((Boolean.FALSE.equals(line.billable()) ? BigDecimal.ZERO : line.estimatedMd()).multiply(line.sellingRateSnapshot()));
                    byRole.put(line.jobRoleCode(), byRole.path(line.jobRoleCode()).decimalValue().add(line.estimatedMd()));
                }
                cost = cost.setScale(0, java.math.RoundingMode.HALF_UP);
                price = price.setScale(0, java.math.RoundingMode.HALF_UP);
                ObjectNode totals = (ObjectNode) estimate.path("totals");
                totals.put("md", md); totals.set("md_by_role", byRole); totals.put("cost", cost); totals.put("price", price);
                if (price.signum() == 0) totals.putNull("margin");
                else totals.put("margin", price.subtract(cost).divide(price, 4, java.math.RoundingMode.HALF_UP));
            }
            // PM 수정 후에는 이전 pricing·일정 파생값을 버리고 같은 계산기로 다시 만든다(옛 공급가액·부가세가 남지 않게).
            JsonNode oldPricing = output.path("pricing");
            com.weave.estimate.dto.CalculationDtos.PreviousInput before = oldPricing.isObject()
                    ? new com.weave.estimate.dto.CalculationDtos.PreviousInput(
                            oldPricing.hasNonNull("total_md") ? new BigDecimal(oldPricing.path("total_md").asText()) : null,
                            oldPricing.hasNonNull("supply_amount") ? oldPricing.path("supply_amount").decimalValue() : null)
                    : null;
            var calculation = estimateFacade.calculateForReview(reviewVersionId, actorMemberId, before);
            if (calculation != null && calculation.pricing() != null) {
                ObjectNode pricing = objectMapper.valueToTree(calculation.pricing());
                if (calculation.snapshot() != null) calculation.snapshot().forEach((k,v) -> pricing.set(k, objectMapper.valueToTree(v)));
                pricing.put("calculated_at", now().toString());
                pricing.put("calculated_by", actorMemberId.toString());
                output.set("pricing", pricing);
                output.set("schedule_detail", objectMapper.valueToTree(calculation.schedule()));
                output.put("contract_version", "agent3-run/2");
                PmEstimateSyncSupport.recalculatePlanDetail(output, pricing, estimateFacade, objectMapper);
            } else {
                output.putNull("pricing");
                output.putNull("schedule_detail");
            }
            estimateFacade.captureCalculation(reviewVersionId, output, actorMemberId);
        }
        String resultId = "agent3-pm-" + UUID.randomUUID();
        if (!output.path("source").isObject()) throw invalid("산정 출처 정보가 없습니다.");
        ((ObjectNode) output.path("source")).put("pm_edit_id", resultId);
        ((ObjectNode) output.path("source")).put("policy_hash", output.path("pricing").path("policy_hash").asText(null));
        ObjectNode meta = output.path("meta").isObject() ? (ObjectNode) output.path("meta") : output.putObject("meta");
        meta.put("result_id", resultId); meta.put("model", "pm-edit"); meta.put("created_at", now().toString());
        // LLM 호출 없이 코드로 문서 초안의 공수·금액·일정 영역을 최신 값으로 동기화하고 Run 대기 상태는 그대로 유지한다.
        PmEstimateSyncSupport.refreshDocuments(output, resultId, objectMapper);
        OffsetDateTime now = now();
        int revision = run.applyEdit(AgentType.AGENT3, previousId, resultId, previous.getUpstreamResultIds(), now);
        String nextBundleJson = null;
        if (run.getStatus() == RunStatus.WAITING_PM_REVIEW) {
            run.updatePendingReviewTarget(resultId);
            Map<String, String> bundleIds = new LinkedHashMap<>();
            if (coord.getReviewBundle() != null) {
                ReviewBundleView prevBundle = parseReviewBundle(coord.getReviewBundle());
                if (prevBundle.resultIds() != null) bundleIds.putAll(prevBundle.resultIds());
            }
            for (AgentType type : AgentType.values()) {
                if (run.agent(type).getCurrentResultId() != null) {
                    bundleIds.put(type.wire(), run.agent(type).getCurrentResultId());
                }
            }
            bundleIds.put(AgentType.AGENT3.wire(), resultId);
            nextBundleJson = serialize(new ReviewBundleView(bundleIds, payloadFingerprint(output.path("documents"))));
        }
        results.save(RunResult.of(run.getRunId(), AgentType.AGENT3, resultId, revision,
                ResultExecutionStatus.COMPLETED, previous.getUpstreamResultIds(), serialize(output), now)
                .markEdit(actorMemberId, previousId, reason));
        coord.update(coord.getCoordinationState(), coord.getExecutionLeases(), nextBundleJson, now);
    }

    private static RunStateException invalid(String message) {
        return new RunStateException(RunErrorCode.INVALID_STATE_TRANSITION, message);
    }
}
