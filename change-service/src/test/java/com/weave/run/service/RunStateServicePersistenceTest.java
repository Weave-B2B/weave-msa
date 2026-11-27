package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunDtos.CommitResultRequest;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.RecordEditRequest;
import com.weave.run.dto.RunDtos.RequestReviewRequest;
import com.weave.run.dto.RunDtos.ResolveReviewRequest;
import com.weave.run.dto.RunDtos.SubmitInputRequest;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.dto.RunDtos.StartAgentRequest;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunStatus;
import com.weave.run.exception.RunErrorCode;
import com.weave.run.exception.RunStateException;
import java.time.Clock;
import java.util.List;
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

/** 로컬 Postgres로 RunStateService의 멱등성·revision 충돌·jsonb 저장을 확인한다. WEAVE_DB_TEST=true일 때만 실행, 롤백된다. */
@DataJpaTest
@org.springframework.test.context.ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({RunStateService.class, RunStateServicePersistenceTest.Config.class})
class RunStateServicePersistenceTest {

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
            return new InternalRunProperties("t", 200);
        }
    }

    @Autowired
    private RunStateService service;
    @Autowired
    private ObjectMapper mapper;
    @MockitoBean
    private RunAuthorizationGateway runAuthorizationGateway;
    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;

    private final UUID actor = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private UUID runId;

    @BeforeEach
    void setUp() {
        UUID crId = UUID.randomUUID();
        when(changeRequestFacade.getCurrentReviewItems(any()))
                .thenReturn(new CurrentReviewItems(crId, projectId, UUID.randomUUID(), List.of()));
        runId = service.create(actor, new CreateRunRequest(projectId, crId)).runId();
    }

    private StateChangeReceipt start(AgentType type, long rev, String op) {
        return service.start(actor, runId, new StartAgentRequest(type, rev, op));
    }

    private CommitResultRequest commit(AgentType type, long rev, String op, String resultId, List<String> upstream) {
        ObjectNode payload = mapper.createObjectNode().put("k", "v");
        return new CommitResultRequest(type, rev, op, resultId, ResultExecutionStatus.COMPLETED, upstream,
                payload, RunStatus.RUNNING);
    }

    @Test
    @DisplayName("같은 변경요청으로 Run을 다시 만들면 기존 Run을 돌려준다")
    void create_isIdempotent() {
        UUID crId = UUID.randomUUID();
        when(changeRequestFacade.getCurrentReviewItems(any()))
                .thenReturn(new CurrentReviewItems(crId, projectId, UUID.randomUUID(), List.of()));
        RunStateView first = service.create(actor, new CreateRunRequest(projectId, crId));
        RunStateView second = service.create(actor, new CreateRunRequest(projectId, crId));
        assertThat(second.runId()).isEqualTo(first.runId());
        assertThat(first.agents()).containsOnlyKeys("agent1", "agent2", "agent3");
    }

    @Test
    @DisplayName("start → commit → get_result 흐름과 revision 증가")
    void startCommitGet() {
        StateChangeReceipt s = start(AgentType.AGENT1, 0, "op-1");
        assertThat(s.stateRevision()).isEqualTo(1);
        StateChangeReceipt c = service.commit(actor, runId, commit(AgentType.AGENT1, 1, "op-2", "r1", List.of()));
        assertThat(c.stateRevision()).isEqualTo(2);
        assertThat(c.resultRevision()).isEqualTo(1);

        var view = service.getResult(actor, runId, "r1");
        assertThat(view.isCurrent()).isTrue();
        assertThat(view.resultPayload().get("k").asText()).isEqualTo("v");
        assertThat(service.get(actor, runId).agents().get("agent1").currentResultId()).isEqualTo("r1");
    }

    @Test
    @DisplayName("같은 operation_id 재전송은 replayed=true로 최초 receipt를 돌려주고 중복 반영하지 않는다")
    void sameOperation_replays() {
        StateChangeReceipt first = start(AgentType.AGENT1, 0, "op-1");
        StateChangeReceipt again = start(AgentType.AGENT1, 0, "op-1");
        assertThat(again.replayed()).isTrue();
        assertThat(again.stateRevision()).isEqualTo(first.stateRevision());
        assertThat(service.get(actor, runId).stateRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 operation_id에 다른 요청이면 OPERATION_CONFLICT")
    void sameOperation_differentRequest() {
        start(AgentType.AGENT1, 0, "op-1");
        assertThatThrownBy(() -> start(AgentType.AGENT2, 0, "op-1"))
                .isInstanceOfSatisfying(RunStateException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.OPERATION_CONFLICT));
    }

    @Test
    @DisplayName("expected_state_revision이 다르면 충돌하고 현재 revision을 알려준다")
    void revisionConflict() {
        assertThatThrownBy(() -> start(AgentType.AGENT1, 7, "op-1"))
                .isInstanceOfSatisfying(RunStateException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.STATE_REVISION_CONFLICT);
                    assertThat(e.getActualStateRevision()).isZero();
                });
    }

    @Test
    @DisplayName("이미 사용한 result_id는 거부된다")
    void resultIdReuse() {
        start(AgentType.AGENT1, 0, "op-1");
        service.commit(actor, runId, commit(AgentType.AGENT1, 1, "op-2", "r1", List.of()));
        start(AgentType.AGENT1, 2, "op-3");
        assertThatThrownBy(() -> service.commit(actor, runId, commit(AgentType.AGENT1, 3, "op-4", "r1", List.of())))
                .isInstanceOfSatisfying(RunStateException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.RESULT_ID_CONFLICT));
    }

    @Test
    @DisplayName("존재하지 않는 결과는 RESULT_NOT_FOUND")
    void resultNotFound() {
        assertThatThrownBy(() -> service.getResult(actor, runId, "nope"))
                .isInstanceOfSatisfying(RunStateException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.RESULT_NOT_FOUND));
    }

    @Test
    @DisplayName("payload가 최대 크기를 넘으면 PAYLOAD_TOO_LARGE")
    void payloadTooLarge() {
        start(AgentType.AGENT1, 0, "op-1");
        ObjectNode big = mapper.createObjectNode().put("k", "x".repeat(500));
        var request = new CommitResultRequest(AgentType.AGENT1, 1L, "op-2", "r1", ResultExecutionStatus.COMPLETED,
                List.of(), big, RunStatus.RUNNING);
        assertThatThrownBy(() -> service.commit(actor, runId, request))
                .isInstanceOfSatisfying(RunStateException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.PAYLOAD_TOO_LARGE));
    }

    @Test
    @DisplayName("사용자 수정은 새 revision을 커밋하고 원본은 그대로 남는다(is_current만 바뀜)")
    void edit_commitsNewRevision() {
        start(AgentType.AGENT1, 0, "op-1");
        service.commit(actor, runId, commit(AgentType.AGENT1, 1, "op-2", "r1", List.of()));
        var edit = new RecordEditRequest(AgentType.AGENT1, 2L, "op-3", "r1", "r1-edit", actor,
                mapper.createObjectNode().put("k", "edited"), "수정");
        StateChangeReceipt receipt = service.recordEdit(actor, runId, edit);
        assertThat(receipt.resultRevision()).isEqualTo(2);
        assertThat(receipt.stateRevision()).isEqualTo(3);

        var original = service.getResult(actor, runId, "r1");
        var edited = service.getResult(actor, runId, "r1-edit");
        assertThat(original.isCurrent()).isFalse();
        assertThat(original.resultPayload().get("k").asText()).isEqualTo("v");
        assertThat(edited.isCurrent()).isTrue();
        assertThat(edited.resultPayload().get("k").asText()).isEqualTo("edited");

        assertThat(service.recordEdit(actor, runId, edit).replayed()).isTrue();
        assertThat(service.get(actor, runId).stateRevision()).isEqualTo(3);
    }

    @Test
    @DisplayName("edited_by가 호출 사용자와 다르면 거부된다")
    void edit_rejectsOtherEditor() {
        var edit = new RecordEditRequest(AgentType.AGENT1, 0L, "op-1", "r1", "r1-edit", UUID.randomUUID(),
                mapper.createObjectNode(), null);
        assertThatThrownBy(() -> service.recordEdit(actor, runId, edit))
                .isInstanceOf(com.weave.global.exception.BusinessException.class);
    }

    @Test
    @DisplayName("검토 요청은 pending_review를 남기고 상태 조회에 보인다")
    void requestReview_setsPending() {
        start(AgentType.AGENT1, 0, "op-1");
        StateChangeReceipt receipt = service.requestReview(actor, runId,
                new RequestReviewRequest(AgentType.AGENT1, 1L, "op-2", null, "PM 확인", "PM_REVIEW"));
        assertThat(receipt.status()).isEqualTo(RunStatus.WAITING_PM_REVIEW);
        RunStateView view = service.get(actor, runId);
        assertThat(view.pendingReview().reason()).isEqualTo("PM 확인");
        assertThat(view.pendingReview().kind()).isEqualTo("PM_REVIEW");
        assertThatThrownBy(() -> start(AgentType.AGENT1, receipt.stateRevision(), "op-3"))
                .isInstanceOfSatisfying(RunStateException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION));
    }

    @Test
    @DisplayName("대기 해제 후 같은 Agent를 다시 시작할 수 있고, 재전송은 replay된다")
    void resolveReview_thenRestart() {
        start(AgentType.AGENT1, 0, "op-1");
        service.requestReview(actor, runId,
                new RequestReviewRequest(AgentType.AGENT1, 1L, "op-2", null, "확인", "INPUT"));
        var resolve = new ResolveReviewRequest(2L, "op-3", actor, "APPROVED", "입력 완료");
        StateChangeReceipt receipt = service.resolveReview(actor, runId, resolve);
        assertThat(receipt.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(service.get(actor, runId).pendingReview()).isNull();
        assertThat(service.resolveReview(actor, runId, resolve).replayed()).isTrue();
        assertThat(service.get(actor, runId).stateRevision()).isEqualTo(3);
    }

    @Test
    @DisplayName("대기가 없거나 resolved_by가 다르면 해제할 수 없다")
    void resolveReview_rejections() {
        start(AgentType.AGENT1, 0, "op-1");
        assertThatThrownBy(() -> service.resolveReview(actor, runId,
                new ResolveReviewRequest(1L, "op-2", actor, "APPROVED", null)))
                .isInstanceOfSatisfying(RunStateException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION));
        assertThatThrownBy(() -> service.resolveReview(actor, runId,
                new ResolveReviewRequest(1L, "op-3", UUID.randomUUID(), "APPROVED", null)))
                .isInstanceOf(com.weave.global.exception.BusinessException.class);
    }

    private UUID createWithInput() {
        UUID crId = UUID.randomUUID();
        when(changeRequestFacade.getCurrentReviewItems(any()))
                .thenReturn(new CurrentReviewItems(crId, projectId, UUID.randomUUID(), List.of()));
        ObjectNode a1 = mapper.createObjectNode().put("message_text", "원문");
        return service.create(actor, new CreateRunRequest(projectId, crId, a1, "RC-1")).runId();
    }

    @Test
    @DisplayName("입력이 없는 Run의 입력 조회는 RUN_INPUT_NOT_FOUND")
    void getInputs_withoutInput() {
        assertThatThrownBy(() -> service.getInputs(actor, runId)).isInstanceOfSatisfying(RunStateException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.INPUT_NOT_FOUND));
    }

    @Test
    @DisplayName("Run 생성 시 최초 입력이 고정되고 재생성해도 바뀌지 않으며, PM 검토는 없다")
    void createWithInput_isFixedOnce() {
        UUID id = createWithInput();
        var view = service.getInputs(actor, id);
        assertThat(view.agent1Input().get("message_text").asText()).isEqualTo("원문");
        assertThat(view.rateCardId()).isEqualTo("RC-1");
        assertThat(view.pmReview()).isNull();
        assertThat(service.get(actor, id).stateRevision()).isZero();
    }

    @Test
    @DisplayName("PM 검토 제출은 새 입력 revision을 만들고 state_revision을 올리며 멱등이다")
    void submitInput_pmReview() {
        UUID id = createWithInput();
        ObjectNode review = mapper.createObjectNode().put("review_id", "rv-1").put("target_result_id", "r2");
        var req = new SubmitInputRequest(0L, "in-1", "PM_REVIEW", actor, review);
        StateChangeReceipt receipt = service.submitInput(actor, id, req);
        assertThat(receipt.stateRevision()).isEqualTo(1);
        assertThat(service.submitInput(actor, id, req).replayed()).isTrue();
        assertThat(service.get(actor, id).stateRevision()).isEqualTo(1);

        service.submitInput(actor, id, new SubmitInputRequest(1L, "in-2", "PM_REVIEW", actor,
                mapper.createObjectNode().put("review_id", "rv-2")));
        var view = service.getInputs(actor, id);
        assertThat(view.pmReview().get("review_id").asText()).isEqualTo("rv-2");
        assertThat(view.pmReviewRevision()).isEqualTo(2);
    }

    @Test
    @DisplayName("입력 제출: revision 충돌, 다른 사용자, 같은 operation_id 다른 내용을 거부한다")
    void submitInput_rejections() {
        UUID id = createWithInput();
        ObjectNode review = mapper.createObjectNode().put("review_id", "rv-1");
        assertThatThrownBy(() -> service.submitInput(actor, id,
                new SubmitInputRequest(5L, "in-1", "PM_REVIEW", actor, review)))
                .isInstanceOfSatisfying(RunStateException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.STATE_REVISION_CONFLICT));
        assertThatThrownBy(() -> service.submitInput(actor, id,
                new SubmitInputRequest(0L, "in-2", "PM_REVIEW", UUID.randomUUID(), review)))
                .isInstanceOf(com.weave.global.exception.BusinessException.class);
        service.submitInput(actor, id, new SubmitInputRequest(0L, "in-3", "PM_REVIEW", actor, review));
        assertThatThrownBy(() -> service.submitInput(actor, id, new SubmitInputRequest(1L, "in-3", "PM_REVIEW",
                actor, mapper.createObjectNode().put("review_id", "other"))))
                .isInstanceOfSatisfying(RunStateException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.OPERATION_CONFLICT));
    }
}
