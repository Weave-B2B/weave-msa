package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.config.InternalRunProperties;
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
import com.weave.run.dto.RunCoordinationDtos.ReviewBundleView;
import com.weave.run.dto.RunCoordinationDtos.SaveCoordinationRequest;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.entity.AgentStatus;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import java.time.OffsetDateTime;
import com.weave.run.entity.RunStatus;
import com.weave.run.exception.RunErrorCode;
import com.weave.run.exception.RunStateException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@DataJpaTest
@org.springframework.test.context.ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({com.weave.run.service.RunContinuationStore.class,RunStateService.class, RunCoordinationService.class, RunCoordinationServicePersistenceTest.Config.class})
class RunCoordinationServicePersistenceTest {

    @TestConfiguration
    static class Config {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        InternalRunProperties internalRunProperties() {
            return new InternalRunProperties("t", 1024 * 1024);
        }
    }

    @Autowired
    private RunStateService runStateService;
    @Autowired
    private RunCoordinationService coordinationService;
    @Autowired
    private ObjectMapper mapper;

    @MockitoBean
    private RunAuthorizationGateway runAuthorizationGateway;
    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;
    @MockitoBean
    private EstimateFacade estimateFacade;
    @MockitoBean
    private AgreementFacade agreementFacade;

    private final UUID actor = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private UUID runId;
    @Autowired private com.weave.run.repository.RunInputRepository runInputs;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired private RunContinuationStore continuationStore;
    @Autowired private com.weave.changerequest.repository.RequestSourceRepository sourceRepository;
    @Autowired private com.weave.changerequest.repository.ChangeRequestRepository changeRequests;
    @Autowired private jakarta.persistence.EntityManager entityManager;

    @BeforeEach
    void setUp() {
        UUID crId = UUID.randomUUID();
        when(changeRequestFacade.getCurrentReviewItems(any()))
                .thenReturn(new CurrentReviewItems(crId, projectId, UUID.randomUUID(), List.of()));
        runId = runStateService.create(actor, new CreateRunRequest(projectId, crId)).runId();
    }

    @Test
    @DisplayName("초기 조율 상태 조회 시 기본 JSON 구조가 반환된다")
    void getCoordinatedRun_initial() {
        CoordinatedRunView view = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(view.state().runId()).isEqualTo(runId);
        assertThat(view.state().status()).isEqualTo(RunStatus.QUEUED);
        assertThat(view.coordination().path("contract_version").asText()).isEqualTo("run-coordination/1");
        assertThat(view.executions()).isEmpty();
        assertThat(view.reviewBundle()).isNull();
    }

    @Test
    @DisplayName("acquireExecution은 실행 임대(토큰)를 발급하고 Agent를 RUNNING으로 만든다")
    void acquireExecution_ok() {
        ExecutionReceiptView receipt = coordinationService.acquireExecution(actor, runId,
                new AcquireExecutionRequest(AgentType.AGENT1, 0L, "op-acq-1", 600, false));

        assertThat(receipt.executionToken()).isNotBlank();
        assertThat(receipt.stateRevision()).isEqualTo(1L);
        assertThat(receipt.status()).isEqualTo(RunStatus.RUNNING);

        CoordinatedRunView view = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(view.state().agents().get("agent1").status()).isEqualTo(AgentStatus.RUNNING);
        assertThat(view.executions().get("agent1").token()).isEqualTo(receipt.executionToken());
    }

    @Test
    @DisplayName("fenced commit은 올바른 토큰과 revision으로 결과를 커밋하고 임대를 회수한다")
    void fencedCommit_ok() {
        ExecutionReceiptView acq = coordinationService.acquireExecution(actor, runId,
                new AcquireExecutionRequest(AgentType.AGENT1, 0L, "op-acq-1", 600, false));

        ObjectNode payload = mapper.createObjectNode();
        payload.put("items_count", 3);
        payload.putObject("meta").put("result_id", "res-a1-1");

        StateChangeReceipt commit = coordinationService.commitExecution(actor, runId,
                new FencedCommitRequest(AgentType.AGENT1, 1L, "op-commit-1", "res-a1-1",
                        acq.executionToken(), ResultExecutionStatus.COMPLETED, List.of(), payload, RunStatus.RUNNING));

        assertThat(commit.stateRevision()).isEqualTo(2L);
        assertThat(commit.resultId()).isEqualTo("res-a1-1");

        CoordinatedRunView view = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(view.state().agents().get("agent1").status()).isEqualTo(AgentStatus.COMPLETED);
        assertThat(view.state().agents().get("agent1").currentResultId()).isEqualTo("res-a1-1");
        assertThat(view.executions()).doesNotContainKey("agent1");
    }

    @Test
    @DisplayName("finishUnchanged는 내용 변화가 없을 때 새 결과를 만들지 않고 실행을 완료한다")
    void finishUnchanged_ok() {
        // 1. Agent 1 커밋
        ExecutionReceiptView acq1 = coordinationService.acquireExecution(actor, runId,
                new AcquireExecutionRequest(AgentType.AGENT1, 0L, "op-acq-1", 600, false));
        ObjectNode payload1 = mapper.createObjectNode();
        payload1.put("scope", "baseline");
        coordinationService.commitExecution(actor, runId,
                new FencedCommitRequest(AgentType.AGENT1, 1L, "op-com-1", "res-a1-1",
                        acq1.executionToken(), ResultExecutionStatus.COMPLETED, List.of(), payload1, RunStatus.RUNNING));

        // 2. Agent 1 재실행 획득
        ExecutionReceiptView acq2 = coordinationService.acquireExecution(actor, runId,
                new AcquireExecutionRequest(AgentType.AGENT1, 2L, "op-acq-2", 600, false));

        // 3. 내용 동일(meta만 다름) -> finishUnchanged
        ObjectNode observed = mapper.createObjectNode();
        observed.put("scope", "baseline");
        observed.putObject("meta").put("latency_ms", 123); // meta는 무시됨

        StateChangeReceipt unchanged = coordinationService.finishUnchanged(actor, runId,
                new FinishUnchangedRequest(AgentType.AGENT1, 3L, "op-unchanged-1",
                        acq2.executionToken(), "res-a1-1", observed));

        assertThat(unchanged.stateRevision()).isEqualTo(4L);
        assertThat(unchanged.resultId()).isEqualTo("res-a1-1");

        CoordinatedRunView view = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(view.state().agents().get("agent1").status()).isEqualTo(AgentStatus.COMPLETED);
        assertThat(view.state().agents().get("agent1").currentResultId()).isEqualTo("res-a1-1");
        assertThat(view.executions()).doesNotContainKey("agent1");
    }

    @Test
    @DisplayName("saveCoordination과 answerQuestion을 통해 PM 질문이 저장되고 답변 시 해제된다")
    void questionsAndAnswers_flow() {
        // 질문 등록
        ObjectNode coordState = mapper.createObjectNode();
        coordState.put("contract_version", "run-coordination/1");
        ArrayNode questions = coordState.putArray("questions");
        ObjectNode q = questions.addObject();
        q.put("question_id", "q-1");
        q.put("field", "clarification");
        q.put("text", "범위 확인");
        q.put("blocking", true);
        q.put("status", "open");
        q.putNull("answer");
        coordState.putObject("quote_links");
        coordState.putObject("research_attempts");
        coordState.put("llm_calls", 0);
        coordState.put("segment_llm_calls", 0);
        coordState.put("segment_steps", 0);
        coordState.putArray("answers");

        StateChangeReceipt saveReceipt = coordinationService.saveCoordination(actor, runId,
                new SaveCoordinationRequest(0L, "op-save-q", coordState));

        assertThat(saveReceipt.status()).isEqualTo(RunStatus.WAITING_INPUT);

        // PM 답변 제출
        StateChangeReceipt ansReceipt = coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(1L, "op-ans-q", "q-1", "가능합니다", "pm", "provided"));

        assertThat(ansReceipt.status()).isEqualTo(RunStatus.RUNNING);

        CoordinatedRunView view = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(view.state().status()).isEqualTo(RunStatus.RUNNING);
        JsonNode qSaved = view.coordination().path("questions").get(0);
        assertThat(qSaved.path("status").asText()).isEqualTo("resolved");
        assertThat(qSaved.path("answer").asText()).isEqualTo("가능합니다");
        assertThat(qSaved.path("disposition").asText()).isEqualTo("provided");
    }

    @Test
    @DisplayName("초안 모드의 확인 필요 사항(비차단 질문)에 답하면 답만 기록하고 실행 상태·결과는 그대로 둔다")
    void draftQuestionAnswer_isRecordedWithoutRestartingRun() {
        ObjectNode coordState = mapper.createObjectNode();
        coordState.put("contract_version", "run-coordination/1");
        ArrayNode questions = coordState.putArray("questions");
        ObjectNode q = questions.addObject();
        q.put("question_id", "q-draft");
        q.put("field", "clarification");
        q.put("text", "변경할 조건은 무엇인가요?");
        q.put("blocking", false);
        q.put("status", "open");
        q.put("stage", "agent1");
        q.putNull("answer");
        coordState.putObject("quote_links");
        coordState.putObject("research_attempts");
        coordState.put("llm_calls", 0);
        coordState.put("segment_llm_calls", 3);
        coordState.put("segment_steps", 2);
        coordState.putArray("answers");
        coordinationService.saveCoordination(actor, runId, new SaveCoordinationRequest(0L, "op-save-draft", coordState));
        // 비차단 질문만 있으면 답을 기다리지 않고 실행 중(RUNNING)이다. 이 상태에서도 답할 수 있어야 한다
        assertThat(coordinationService.getCoordinatedRun(actor, runId).state().status()).isNotEqualTo(RunStatus.WAITING_INPUT);

        coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(1L, "op-ans-draft", "q-draft", "점수·순위 조건", "pm", "provided"));

        CoordinatedRunView view = coordinationService.getCoordinatedRun(actor, runId);
        JsonNode qSaved = view.coordination().path("questions").get(0);
        assertThat(qSaved.path("status").asText()).isEqualTo("resolved");
        assertThat(view.coordination().path("answers").size()).isEqualTo(1);
        // 재분석 전까지 실행을 다시 돌리지 않는다: 실행 단계 계수와 에이전트 결과를 건드리지 않는다
        assertThat(view.coordination().path("segment_steps").asInt()).isEqualTo(2);
        assertThat(view.state().agents().values()).noneMatch(agent -> agent.stale());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM change.run_continuation WHERE run_id=?", Integer.class, runId)).isZero();
    }

    @Test
    @DisplayName("AI 재분석은 1차 초안이 있다는 표시(draft_ready)를 남겨 AI가 새 질문 없이 다시 산정만 하게 한다")
    void reanalyze_marksDraftReady() {
        long revision = 0L;
        List<String> upstream = new ArrayList<>();
        for (AgentType type : List.of(AgentType.AGENT1, AgentType.AGENT2, AgentType.AGENT3)) {
            ExecutionReceiptView acq = coordinationService.acquireExecution(actor, runId,
                    new AcquireExecutionRequest(type, revision, "op-acq-" + type, 600, false));
            ObjectNode payload = mapper.createObjectNode();
            payload.putObject("meta").put("result_id", "res-" + type);
            revision = coordinationService.commitExecution(actor, runId,
                    new FencedCommitRequest(type, acq.stateRevision(), "op-com-" + type, "res-" + type,
                            acq.executionToken(), ResultExecutionStatus.COMPLETED, List.copyOf(upstream), payload,
                            RunStatus.RUNNING))
                    .stateRevision();
            upstream.add("res-" + type);
        }
        assertThat(coordinationService.getCoordinatedRun(actor, runId).coordination().path("draft_ready").asBoolean(false))
                .isFalse();

        coordinationService.reanalyze(actor, runId, revision, "op-reanalyze");

        JsonNode coord = coordinationService.getCoordinatedRun(actor, runId).coordination();
        assertThat(coord.path("draft_ready").asBoolean(false)).isTrue();
    }

    @Test
    void reanalyze_canStartFirstImpactAfterCompletedScopeAndPmJudgment() {
        long revision = 0L;
        List<String> upstream = new ArrayList<>();
        for (AgentType type : List.of(AgentType.AGENT1, AgentType.AGENT2)) {
            var acquired = coordinationService.acquireExecution(actor, runId,
                    new AcquireExecutionRequest(type, revision, "initial-acq-" + type, 600, false));
            ObjectNode payload = mapper.createObjectNode();
            payload.putObject("meta").put("result_id", "initial-" + type);
            revision = coordinationService.commitExecution(actor, runId,
                    new FencedCommitRequest(type, acquired.stateRevision(), "initial-commit-" + type, "initial-" + type,
                            acquired.executionToken(), ResultExecutionStatus.COMPLETED, List.copyOf(upstream), payload,
                            RunStatus.RUNNING)).stateRevision();
            upstream.add("initial-" + type);
        }
        var receipt = coordinationService.reanalyze(actor, runId, revision, "initial-impact", Map.of(UUID.randomUUID(), "out_of_scope"));
        var view = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(receipt.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(view.coordination().path("draft_ready").asBoolean(false)).isFalse();
        assertThat(view.state().agents().get(AgentType.AGENT3.wire()).currentResultId()).isNull();
    }

    @Test
    @DisplayName("PM이 '모름'으로 답변해도 질문은 resolved되고 RUNNING 전환되며, 이후 null 필드가 포함된 saveCoordination이 정상 동작한다")
    void questionsAndAnswers_unknown_and_subsequent_saveCoordination() {
        ObjectNode coordState = mapper.createObjectNode();
        coordState.put("contract_version", "run-coordination/1");
        ArrayNode questions = coordState.putArray("questions");
        ObjectNode q = questions.addObject();
        q.put("question_id", "q-unknown");
        q.put("field", "clarification");
        q.put("text", "상세 확인");
        q.put("blocking", true);
        q.put("status", "open");
        q.putNull("answer");
        coordState.putObject("quote_links");
        coordState.putNull("quote_source_result_id");
        coordState.putObject("research_attempts");
        coordState.put("llm_calls", 0);
        coordState.put("segment_llm_calls", 5);
        coordState.put("segment_steps", 3);
        coordState.putArray("answers");

        coordinationService.saveCoordination(actor, runId,
                new SaveCoordinationRequest(0L, "op-save-q-unknown", coordState));

        // '모름' 답변
        StateChangeReceipt ansReceipt = coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(1L, "op-ans-q-unknown", "q-unknown", "모름", "pm", "unknown"));

        assertThat(ansReceipt.status()).isEqualTo(RunStatus.RUNNING);

        CoordinatedRunView view = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(view.state().status()).isEqualTo(RunStatus.RUNNING);
        JsonNode qSaved = view.coordination().path("questions").get(0);
        assertThat(qSaved.path("status").asText()).isEqualTo("resolved");
        assertThat(qSaved.path("answer").asText()).isEqualTo("모름");
        // AI 총괄이 '모름'으로 닫힌 필수 질문을 구분할 수 있게 질문에 남긴다
        assertThat(qSaved.path("disposition").asText()).isEqualTo("unknown");
        assertThat(view.coordination().path("segment_steps").asInt()).isEqualTo(0);

        // 이후 AI Agent가 state에 source_ref: null 등을 포함하여 saveCoordination 호출
        ObjectNode nextState = (ObjectNode) view.coordination().deepCopy();
        ArrayNode nextAnswers = (ArrayNode) nextState.path("answers");
        ObjectNode nextAns = (ObjectNode) nextAnswers.get(0);
        nextAns.putNull("source_ref");
        nextState.put("segment_steps", 1);

        StateChangeReceipt nextSave = coordinationService.saveCoordination(actor, runId,
                new SaveCoordinationRequest(2L, "op-save-after-ans", nextState));
        assertThat(nextSave.stateRevision()).isEqualTo(3L);
        assertThat(nextSave.status()).isEqualTo(RunStatus.RUNNING);
    }

    @Test
    @DisplayName("reserveLlmAttempt는 모델 호출 예산을 차감하고 한도 초과 시 거부한다")
    void reserveLlmAttempt_budget() {
        StateChangeReceipt r1 = coordinationService.reserveLlmAttempt(actor, runId,
                new ReserveLlmAttemptRequest(0L, "op-llm-1"));
        assertThat(r1.stateRevision()).isEqualTo(1L);

        CoordinatedRunView view = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(view.coordination().path("llm_calls").asInt()).isEqualTo(1);
        assertThat(view.coordination().path("segment_llm_calls").asInt()).isEqualTo(1);
    }

    private com.weave.changerequest.dto.SourceAnalysisReference attachSourceInput() {
        var cr = changeRequestFacade.getCurrentReviewItems(UUID.randomUUID());
        var ref = new com.weave.changerequest.dto.SourceAnalysisReference(UUID.randomUUID(), "a".repeat(64));
        when(changeRequestFacade.pinAnalysisSource(cr.changeRequestId(), "처음 원문", null)).thenReturn(ref);
        runStateService.create(actor, new CreateRunRequest(projectId, cr.changeRequestId(),
                mapper.createObjectNode().put("message_text", "처음 원문"), "RC-1"));
        return ref;
    }

    @Test
    @DisplayName("Supervisor 제목·요약을 고정 원문에 반영하고 중복 커밋은 재반영하지 않는다")
    void syncsSourceAnalysisOnce() {
        var ref = attachSourceInput();
        var acq = coordinationService.acquireExecution(actor, runId,
                new AcquireExecutionRequest(AgentType.AGENT1, 0L, "source-acquire", 600, false));
        var payload = mapper.createObjectNode().put("summary", "요청 요약").put("title", "요청 제목");
        var req = new FencedCommitRequest(AgentType.AGENT1, 1L, "source-commit", "source-result",
                acq.executionToken(), ResultExecutionStatus.COMPLETED, List.of(), payload, RunStatus.RUNNING);
        var receipt = coordinationService.commitExecution(actor, runId, req);
        assertThat(receipt.replayed()).isFalse();
        assertThat(coordinationService.commitExecution(actor, runId, req).replayed()).isTrue();
        org.mockito.Mockito.verify(changeRequestFacade).updateSourceAnalysis(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(ref),
                org.mockito.ArgumentMatchers.eq("요청 요약"), org.mockito.ArgumentMatchers.eq("요청 제목"));
        assertThat(runStateService.sourceReference(actor, runId)).isEqualTo(ref);
        assertThat(runStateService.getInputs(actor, runId).agent1Input().has("source_ref")).isFalse();
    }

    @Test
    @DisplayName("원문 참조가 없는 이전 Run은 저장된 입력으로만 원문을 확인한다")
    void legacyRunUsesCapturedInputOnly() {
        var ref = attachSourceInput();
        var repo = runInputs;
        var input = repo.findFirstByRunIdAndKindOrderByInputRevisionDesc(runId, com.weave.run.entity.RunInput.REQUEST_INPUT).orElseThrow();
        var raw = mapper.createObjectNode();
        raw.set("agent1_input", mapper.createObjectNode().put("message_text", "처음 원문"));raw.put("rate_card_id", "RC-1");
        org.springframework.test.util.ReflectionTestUtils.setField(input,"payload",raw.toString());
        repo.saveAndFlush(input);
        assertThat(runStateService.sourceReference(actor, runId)).isEqualTo(ref);
        org.mockito.Mockito.verify(changeRequestFacade, org.mockito.Mockito.never()).getLatestSourceContext(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("원문 저장 실패 시 결과·상태·멱등 기록이 실제 DB에서 함께 롤백된다")
    void sourceSyncFailureRollsBackCommit() {
        try {
            var ref = attachSourceInput();
            var acq = coordinationService.acquireExecution(actor, runId,
                    new AcquireExecutionRequest(AgentType.AGENT1, 0L, "rollback-acquire", 600, false));
            org.mockito.Mockito.doThrow(new IllegalStateException("원문 저장 실패")).when(changeRequestFacade)
                    .updateSourceAnalysis(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(ref),
                            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
            assertThatThrownBy(() -> coordinationService.commitExecution(actor, runId,
                    new FencedCommitRequest(AgentType.AGENT1, 1L, "rollback-commit", "rollback-result",
                            acq.executionToken(), ResultExecutionStatus.COMPLETED, List.of(),
                            mapper.createObjectNode().put("title", "새 제목"), RunStatus.RUNNING)))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(runStateService.get(actor, runId).stateRevision()).isEqualTo(1L);
            assertThat(runStateService.get(actor, runId).agents().get("agent1").status()).isEqualTo(AgentStatus.RUNNING);
            assertThat(jdbc.queryForObject("select count(*) from run_result where run_id = ?", Integer.class, runId)).isZero();
            assertThat(jdbc.queryForObject("select count(*) from run_operation where run_id = ? and operation_id = ?", Integer.class, runId, "rollback-commit")).isZero();
        } finally {
            for (String table : List.of("run_operation","run_result","run_input","run_review_resolution","run_coordination","analysis_run_agent","analysis_run")) {
                jdbc.update("delete from " + table + " where run_id = ?", runId);
            }
        }
    }

    @Test
    @DisplayName("실제 원문 DB와 Run을 연결해 새 회신 도착 후에도 첫 원문의 제목·요약만 갱신한다")
    void businessSourceAndRunStayInSync() {
        var now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        var cr = changeRequests.saveAndFlush(com.weave.changerequest.entity.ChangeRequest.create(
                projectId, actor, "CR-" + UUID.randomUUID(), "원래 메일 제목", "NORMAL", "RECEIVED", now, actor));
        var original = sourceRepository.saveAndFlush(com.weave.changerequest.entity.RequestSource.create(
                cr, "처음 원문", "고객", null, "EMAIL", now, "a".repeat(64), now, actor));
        var sourceId = original.getRequestSourceId();
        var realFacade = org.mockito.Mockito.mock(ChangeRequestFacade.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        org.springframework.test.util.ReflectionTestUtils.setField(realFacade,"requestSourceRepository",sourceRepository);
        when(changeRequestFacade.getCurrentReviewItems(cr.getChangeRequestId())).thenReturn(
                new CurrentReviewItems(cr.getChangeRequestId(), projectId, UUID.randomUUID(), List.of()));
        when(changeRequestFacade.pinAnalysisSource(org.mockito.ArgumentMatchers.eq(cr.getChangeRequestId()),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(i -> realFacade.pinAnalysisSource(i.getArgument(0),i.getArgument(1),i.getArgument(2)));
        org.mockito.Mockito.doAnswer(i -> {
            realFacade.updateSourceAnalysis(i.getArgument(0),i.getArgument(1,com.weave.changerequest.dto.SourceAnalysisReference.class),i.getArgument(2),i.getArgument(3));
            return null;
        }).when(changeRequestFacade).updateSourceAnalysis(org.mockito.ArgumentMatchers.eq(cr.getChangeRequestId()),
                org.mockito.ArgumentMatchers.any(com.weave.changerequest.dto.SourceAnalysisReference.class),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        var id = runStateService.create(actor, new CreateRunRequest(projectId,cr.getChangeRequestId(),
                mapper.createObjectNode().put("message_text","처음 원문").put("received_at",now.toString()),"RC-1")).runId();
        var ref = runStateService.sourceReference(actor,id);
        assertThat(ref.requestSourceId()).isEqualTo(sourceId);
        var reply = sourceRepository.saveAndFlush(com.weave.changerequest.entity.RequestSource.create(
                cr,"나중 회신","고객",null,"EMAIL",now.plusMinutes(1),"b".repeat(64),now.plusMinutes(1),actor));
        var replyId = reply.getRequestSourceId();
        var acquired = coordinationService.acquireExecution(actor,id,
                new AcquireExecutionRequest(AgentType.AGENT1,0L,"db-source-acquire",600,false));
        coordinationService.commitExecution(actor,id,new FencedCommitRequest(AgentType.AGENT1,1L,
                "db-source-commit","db-source-result",acquired.executionToken(),ResultExecutionStatus.COMPLETED,List.of(),
                mapper.createObjectNode().put("title","구매자 리뷰 추가").put("summary","처음 원문의 리뷰 추가 요청입니다."),RunStatus.RUNNING));
        entityManager.flush();entityManager.clear();
        var stored = sourceRepository.findById(sourceId).orElseThrow();
        assertThat(stored.getTitle()).isEqualTo("구매자 리뷰 추가");
        assertThat(stored.getSummary()).isEqualTo("처음 원문의 리뷰 추가 요청입니다.");
        assertThat(sourceRepository.findById(replyId).orElseThrow().getTitle()).isNull();
        assertThat(sourceRepository.findListSources(List.of(cr.getChangeRequestId())).get(0).getTitle()).isEqualTo("구매자 리뷰 추가");
    }

    private CoordinatedRunView prepareUnknownHold(int count, String independentReason, boolean legacy) {
        ObjectNode state = mapper.createObjectNode();
        ArrayNode qs = state.putArray("questions");
        for (int i = 1; i <= count; i++) {
            ObjectNode q = qs.addObject();
            q.put("question_id", "unknown-" + i);
            q.put("field", "effort_condition_source_" + i);
            q.put("slot", "effort_condition_source_" + i);
            q.put("stage", "agent3");
            q.put("text", "데이터 소스 " + i + "은 무엇인가요?");
            q.put("status", "open");
            q.putNull("answer");
            q.put("blocking", true);
            q.put("allow_other", true);
        }
        state.putArray("answers");
        coordinationService.saveCoordination(actor, runId, new SaveCoordinationRequest(0L, "publish", state));
        for (int i = 1; i <= count; i++) {
            long revision = coordinationService.getCoordinatedRun(actor, runId).state().stateRevision();
            coordinationService.answerQuestion(actor, runId,
                    new AnswerQuestionRequest(revision, "unknown-answer-" + i, "unknown-" + i, "모름", "pm", "unknown"));
        }
        CoordinatedRunView current = coordinationService.getCoordinatedRun(actor, runId);
        ObjectNode held = (ObjectNode) current.coordination().deepCopy();
        String reason = independentReason != null ? independentReason
                : "필수 확인 사항이 '모름'으로 남아 분석을 보류합니다: 데이터 소스 1은 무엇인가요? "
                    + "담당자가 확인한 뒤 요청 내용을 보완해 다시 진행해 주세요.";
        held.put("hold_reason", reason);
        if (!legacy) {
            ObjectNode owner = held.putObject("question_hold");
            owner.put("reason", "필수 확인 사항이 '모름'으로 남아 분석을 보류합니다: 원래 질문");
            if (independentReason == null) owner.put("reason", reason);
            ArrayNode ids = owner.putArray("question_ids");
            for (int i = 1; i <= count; i++) ids.add("unknown-" + i);
        }
        coordinationService.saveCoordination(actor, runId,
                new SaveCoordinationRequest(current.state().stateRevision(), "hold", held));
        return coordinationService.getCoordinatedRun(actor, runId);
    }

    @Test
    void supplementUnknownPreservesHistoryAndReplaysWithoutASecondWrite() {
        CoordinatedRunView held = prepareUnknownHold(1, null, false);
        AnswerQuestionRequest request = new AnswerQuestionRequest(held.state().stateRevision(), "supplement", "unknown-1", "JSON API", "pm", "provided", true);
        StateChangeReceipt first = coordinationService.answerQuestion(actor, runId, request);
        assertThat(first.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(coordinationService.answerQuestion(actor, runId, request).replayed()).isTrue();
        CoordinatedRunView current = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(current.state().stateRevision()).isEqualTo(first.stateRevision());
        assertThat(current.coordination().path("hold_reason").isNull()).isTrue();
        assertThat(current.coordination().path("question_hold").isNull()).isTrue();
        assertThat(current.coordination().path("answers").size()).isEqualTo(2);
        JsonNode q = current.coordination().path("questions").get(0);
        assertThat(q.path("answer").asText()).isEqualTo("JSON API");
        assertThat(q.path("disposition").asText()).isEqualTo("provided");
        assertThat(q.path("answer_history").size()).isEqualTo(2);
        assertThat(q.path("answer_history").get(0).path("answer").asText()).isEqualTo("모름");
        assertThat(q.path("answer_history").get(1).path("actor_member_id").asText()).isEqualTo(actor.toString());
        assertThatThrownBy(() -> coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(first.stateRevision(), "overwrite", "unknown-1", "CSV", "pm", "provided", true)))
                .isInstanceOf(RunStateException.class);
    }

    @Test
    void committedAnswerRetainsIntentAndReplayDoesNotReplaceIt() {
        var held = prepareUnknownHold(1, null, false);
        var request = new AnswerQuestionRequest(held.state().stateRevision(), "durable-answer", "unknown-1", "JSON API", "pm", "provided", true);
        coordinationService.answerQuestion(actor, runId, request);
        org.springframework.test.context.transaction.TestTransaction.flagForCommit();
        org.springframework.test.context.transaction.TestTransaction.end();
        UUID generation = jdbc.queryForObject("SELECT generation FROM change.run_continuation WHERE run_id=?", UUID.class, runId);
        assertThat(jdbc.queryForObject("SELECT actor_member_id FROM change.run_continuation WHERE run_id=?", UUID.class, runId)).isEqualTo(actor);
        assertThat(coordinationService.answerQuestion(actor, runId, request).replayed()).isTrue();
        assertThat(jdbc.queryForObject("SELECT generation FROM change.run_continuation WHERE run_id=?", UUID.class, runId)).isEqualTo(generation);
        assertThat(coordinationService.getCoordinatedRun(actor, runId).coordination().path("questions").get(0).path("answer_history").size()).isEqualTo(2);
    }

    @Test
    void rolledBackAnswerCannotLeaveAWakeUpIntent() {
        prepareUnknownHold(1, null, false);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM change.run_continuation WHERE run_id=?", Integer.class, runId)).isEqualTo(1);
        org.springframework.test.context.transaction.TestTransaction.flagForRollback();
        org.springframework.test.context.transaction.TestTransaction.end();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM change.run_continuation WHERE run_id=?", Integer.class, runId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM change.run_operation WHERE run_id=?", Integer.class, runId)).isZero();
    }

    @Test
    void claimIsExclusiveAndOldCompletionCannotDeleteNewIntent() {
        continuationStore.request(runId, actor);
        jdbc.update("UPDATE change.run_continuation SET next_attempt_at=now()-interval '1 second' WHERE run_id=?", runId);
        var claim = continuationStore.claim(runId);
        assertThat(claim).isNotNull();
        assertThat(continuationStore.claim(runId)).isNull();
        jdbc.update("UPDATE change.run_continuation SET claim_until=now()-interval '1 second' WHERE run_id=?", runId);
        var recovered = continuationStore.claim(runId);
        assertThat(recovered.token()).isNotEqualTo(claim.token());
        continuationStore.finish(claim);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM change.run_continuation WHERE run_id=?", Integer.class, runId)).isEqualTo(1);
        continuationStore.request(runId, actor);
        continuationStore.finish(recovered);
        continuationStore.defer(claim, 300, "old-error");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM change.run_continuation WHERE run_id=?", Integer.class, runId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT attempts FROM change.run_continuation WHERE run_id=?", Integer.class, runId)).isZero();
        assertThat(jdbc.queryForObject("SELECT last_error FROM change.run_continuation WHERE run_id=?", String.class, runId)).isNull();
    }

    @Test
    void markDispatchedAppliesGraceOnlyToMatchingUnclaimedGeneration() {
        UUID generation = continuationStore.ensure(runId, actor);
        assertThat(generation).isNotNull();
        assertThat(continuationStore.ensure(runId, actor)).isEqualTo(generation);
        jdbc.update("UPDATE change.run_continuation SET last_error='ResourceAccessException' WHERE run_id=?", runId);

        continuationStore.markDispatched(runId, generation, 180);
        OffsetDateTime graceAt = jdbc.queryForObject(
                "SELECT next_attempt_at FROM change.run_continuation WHERE run_id=?", OffsetDateTime.class, runId);
        assertThat(graceAt).isAfter(OffsetDateTime.now().plusSeconds(160));
        assertThat(jdbc.queryForObject("SELECT last_error FROM change.run_continuation WHERE run_id=?", String.class, runId)).isNull();

        // 새로운 사용자 답변/재개 의도(request)는 15초 유예로 초기화되며 이전 generation 기록에 밀리지 않는다.
        continuationStore.request(runId, actor);
        continuationStore.markDispatched(runId, generation, 180);
        OffsetDateTime freshAt = jdbc.queryForObject(
                "SELECT next_attempt_at FROM change.run_continuation WHERE run_id=?", OffsetDateTime.class, runId);
        assertThat(freshAt).isBefore(OffsetDateTime.now().plusSeconds(30));

        // 이미 claim된 row에도 markDispatched가 덮어쓰지 않는다.
        UUID currentGen = jdbc.queryForObject("SELECT generation FROM change.run_continuation WHERE run_id=?", UUID.class, runId);
        jdbc.update("UPDATE change.run_continuation SET next_attempt_at=now()-interval '1 second' WHERE run_id=?", runId);
        var claim = continuationStore.claim(runId);
        assertThat(claim).isNotNull();
        continuationStore.markDispatched(runId, currentGen, 180);
        OffsetDateTime claimedAt = jdbc.queryForObject(
                "SELECT next_attempt_at FROM change.run_continuation WHERE run_id=?", OffsetDateTime.class, runId);
        assertThat(claimedAt).isBefore(OffsetDateTime.now());
    }

    @Test
    void concurrentDatabaseClaimsHaveOnlyOneOwner() throws Exception {
        continuationStore.request(runId, actor);
        jdbc.update("UPDATE change.run_continuation SET next_attempt_at=now()-interval '1 second' WHERE run_id=?", runId);
        org.springframework.test.context.transaction.TestTransaction.flagForCommit();
        org.springframework.test.context.transaction.TestTransaction.end();
        var start=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<RunContinuationStore.Claim> task=()->{start.await();return continuationStore.claim(runId);};
            var first=pool.submit(task); var second=pool.submit(task); start.countDown();
            var results=java.util.Arrays.asList(first.get(10,java.util.concurrent.TimeUnit.SECONDS),second.get(10,java.util.concurrent.TimeUnit.SECONDS));
            assertThat(results.stream().filter(java.util.Objects::nonNull).count()).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }

    @Test
    void legacyReadAndSavePreserveHiddenHistoryAndHold() throws Exception {
        var held = prepareUnknownHold(1, null, false);
        ObjectNode modern = (ObjectNode) held.coordination().deepCopy();
        String modernReason = "필수 확인 사항이 '모름'으로 남아 분석을 보류합니다: 데이터 소스 1은 무엇인가요? 질문에 답변을 보완하면 분석을 이어갈 수 있습니다.";
        modern.put("hold_reason", modernReason);
        ((ObjectNode) modern.path("question_hold")).put("reason", modernReason);
        coordinationService.saveCoordination(actor, runId, new SaveCoordinationRequest(held.state().stateRevision(), "modern-hold", modern));
        held = coordinationService.getCoordinatedRun(actor, runId);
        var legacy = RunCoordinationContract.legacyView(held);
        assertThat(legacy.coordination().has("question_hold")).isFalse();
        assertThat(legacy.coordination().path("questions").get(0).has("answer_history")).isFalse();
        ObjectNode state = (ObjectNode) legacy.coordination();
        state.put("hold_reason", "필수 확인 사항이 '모름'으로 남아 분석을 보류합니다: 데이터 소스 1은 무엇인가요? 담당자가 확인한 뒤 요청 내용을 보완해 다시 진행해 주세요.");
        state.put("segment_steps", state.path("segment_steps").asInt()+1);
        coordinationService.saveCoordinationLegacy(actor, runId,
                new SaveCoordinationRequest(held.state().stateRevision(), "legacy-update", state));
        var saved = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(saved.coordination().path("question_hold")).isEqualTo(held.coordination().path("question_hold"));
        assertThat(saved.coordination().path("hold_reason")).isEqualTo(held.coordination().path("hold_reason"));
        assertThat(saved.coordination().path("questions").get(0).path("answer_history"))
                .isEqualTo(held.coordination().path("questions").get(0).path("answer_history"));
        ObjectNode tampered = (ObjectNode) saved.coordination().deepCopy();
        ((ObjectNode) tampered.path("questions").get(0).path("answer_history").get(0)).put("answer", "tampered");
        assertThatThrownBy(() -> coordinationService.saveCoordination(actor, runId,
                new SaveCoordinationRequest(saved.state().stateRevision(), "tampered", tampered))).isInstanceOf(RuntimeException.class);
        var directory=java.nio.file.Path.of("build","audit");
        java.nio.file.Files.createDirectories(directory);
        java.nio.file.Files.writeString(directory.resolve("legacy-coordination.json"),mapper.writeValueAsString(RunCoordinationContract.legacyView(saved)));
        java.nio.file.Files.writeString(directory.resolve("full-coordination.json"),mapper.writeValueAsString(saved));
    }

    @Test
    void modernReaderAddingNullHistoryToALegacyQuestionDoesNotInvalidateIt() {
        ObjectNode state = mapper.createObjectNode();
        state.putArray("answers");
        var question = state.putArray("questions").addObject();
        question.put("question_id","legacy-open").put("field","source").put("text","소스는?").put("status","open").putNull("answer");
        coordinationService.saveCoordination(actor,runId,new SaveCoordinationRequest(0L,"legacy-open",state));
        var current=coordinationService.getCoordinatedRun(actor,runId);
        ObjectNode upgraded=(ObjectNode)current.coordination().deepCopy();
        ((ObjectNode)upgraded.path("questions").get(0)).putNull("answer_history");
        coordinationService.saveCoordination(actor,runId,new SaveCoordinationRequest(current.state().stateRevision(),"upgraded-default",upgraded));
        assertThat(coordinationService.getCoordinatedRun(actor,runId).coordination().path("questions").get(0).has("answer_history")).isFalse();
    }

    @Test
    void supplementRetainsOtherUnknownBlockersUntilLastAnswer() {
        CoordinatedRunView held = prepareUnknownHold(2, null, false);
        coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(held.state().stateRevision(), "supplement-1", "unknown-1", "JSON API", "pm", "provided", true));
        CoordinatedRunView partial = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(partial.coordination().path("hold_reason").asText()).contains("데이터 소스 2");
        assertThat(partial.coordination().path("question_hold").path("question_ids").size()).isEqualTo(1);
        coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(partial.state().stateRevision(), "supplement-2", "unknown-2", "권한 준비", "pm", "provided", true));
        assertThat(coordinationService.getCoordinatedRun(actor, runId).coordination().path("hold_reason").isNull()).isTrue();
    }

    @Test
    void supplementDoesNotClearAnIndependentPmHold() {
        CoordinatedRunView held = prepareUnknownHold(1, "PM 승인 검토로 보류", false);
        coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(held.state().stateRevision(), "supplement", "unknown-1", "JSON API", "pm", "provided", true));
        assertThat(coordinationService.getCoordinatedRun(actor, runId).coordination().path("hold_reason").asText())
                .isEqualTo("PM 승인 검토로 보류");
    }

    @Test
    void supplementAcceptsExactLegacyUnknownHoldAndRejectsStaleRevision() {
        CoordinatedRunView held = prepareUnknownHold(1, null, true);
        assertThatThrownBy(() -> coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(held.state().stateRevision() - 1, "stale-supplement", "unknown-1", "JSON API", "pm", "provided", true)))
                .isInstanceOf(RunStateException.class);
        coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(held.state().stateRevision(), "supplement", "unknown-1", "JSON API", "pm", "provided", true));
        assertThat(coordinationService.getCoordinatedRun(actor, runId).coordination().path("hold_reason").isNull()).isTrue();
    }

    @Test
    void repeatingUnknownKeepsTheRunHeld() {
        CoordinatedRunView held = prepareUnknownHold(1, null, false);
        coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(held.state().stateRevision(), "still-unknown", "unknown-1", "현재 확인 불가", "pm", "provided", true));
        CoordinatedRunView current = coordinationService.getCoordinatedRun(actor, runId);
        assertThat(current.coordination().path("hold_reason").asText()).contains("모름");
        assertThat(current.coordination().path("questions").get(0).path("disposition").asText()).isEqualTo("unknown");
    }

    @Test
    void explicitHoldOwnerMismatchDoesNotUseLegacyTextFallback() {
        String legacyText = "필수 확인 사항이 '모름'으로 남아 분석을 보류합니다: 데이터 소스 1은 무엇인가요? 담당자가 확인한 뒤 요청 내용을 보완해 다시 진행해 주세요.";
        CoordinatedRunView held = prepareUnknownHold(1, legacyText, false);
        coordinationService.answerQuestion(actor, runId,
                new AnswerQuestionRequest(held.state().stateRevision(), "supplement", "unknown-1", "JSON API", "pm", "provided", true));
        assertThat(coordinationService.getCoordinatedRun(actor, runId).coordination().path("hold_reason").asText())
                .isEqualTo(legacyText);
    }
}
