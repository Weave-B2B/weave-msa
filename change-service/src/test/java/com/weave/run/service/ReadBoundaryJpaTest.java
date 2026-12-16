package com.weave.run.service;

import com.weave.change.integration.*;
import com.weave.changerequest.dto.*;
import com.weave.changerequest.entity.*;
import com.weave.changerequest.repository.*;
import com.weave.changerequest.service.*;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.global.exception.*;
import com.weave.run.client.AiOrchestrationClient;
import com.weave.run.dto.orchestration.OrchestrationDtos.*;
import com.weave.run.integration.RunProjectGateway;
import com.weave.run.dispatch.OrchestrationDispatcher;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.weave.run.entity.*;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.repository.*;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import java.time.OffsetDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 전용 테스트 풀·직렬 실행. 테스트 트랜잭션 없이 저장을 커밋하고 자기 데이터만 정리한다. */
@SpringBootTest(classes = ChangeServiceApplication.class, properties = {
        "app.ai.continuation-recovery-enabled=false", "app.sqs.enabled=false", "app.gmail.enabled=false",
        "spring.datasource.hikari.pool-name=change-read-boundary-test", "storage.s3.auto-create-bucket=false"})
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@DirtiesContext
@Isolated
class ReadBoundaryJpaTest {
    @Autowired ChangeRequestListService lists;
    @Autowired OrchestrationBridgeService bridge;
    @Autowired ChangeRequestViewService views;
    @Autowired ChangeRequestRepository requests;
    @Autowired AnalysisRunRepository runs;
    @Autowired RunResultRepository results;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired HikariDataSource pool;
    @MockitoBean ChangeIdentityGateway identity;
    @MockitoBean ChangeProjectGateway project;
    @MockitoBean RunAuthorizationGateway authorization;
    @MockitoBean AiOrchestrationClient ai;
    @MockitoBean RunProjectGateway runProject;
    @MockitoBean OrchestrationDispatcher dispatcher;
    @MockitoBean com.weave.mail.scheduler.MailWatchRenewScheduler mailScheduler;
    UUID projectId, actor, crId, secondId, reviewId, itemId, runId;
    OffsetDateTime now;
    final UUID rateCardId = UUID.randomUUID(), baselineId = UUID.randomUUID();

    @BeforeEach void seed() {
        projectId = UUID.randomUUID(); actor = UUID.randomUUID(); now = OffsetDateTime.now().withNano(0);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var cr = requests.saveAndFlush(ChangeRequest.create(projectId, null, "CR-1", "검색 요청", "NORMAL", "RECEIVED", now, actor));
            crId = cr.getChangeRequestId();
            var review = ReviewVersion.createDraft(cr, UUID.randomUUID(), 1, now, actor);
            em.persist(review); em.flush(); reviewId = review.getReviewVersionId();
            cr.changeCurrentReviewVersion(review);
            var item = RequestItem.createManual(review, null, UUID.randomUUID(), "function", null, null, "검색", null, null,
                    "테스트", List.of(), now, actor);
            em.persist(item); em.flush(); itemId = item.getRequestItemId();
            var second = requests.saveAndFlush(ChangeRequest.create(projectId, null, "CR-2", "두 번째", "NORMAL", "RECEIVED", now.minusSeconds(1), actor));
            secondId = second.getChangeRequestId();
            var secondReview = ReviewVersion.createDraft(second, UUID.randomUUID(), 1, now, actor);
            em.persist(secondReview); second.changeCurrentReviewVersion(secondReview);
            var run = AnalysisRun.create(projectId, crId, actor, now);
            run.startAgent(AgentType.AGENT1, now);
            run.applyCommit(AgentType.AGENT1, "a1", ResultExecutionStatus.COMPLETED, List.of(), RunStatus.RUNNING, now);
            runId = run.getRunId(); runs.saveAndFlush(run);
            results.saveAndFlush(RunResult.of(runId, AgentType.AGENT1, "a1", 1, ResultExecutionStatus.COMPLETED, List.of(),
                    "{\"items\":[{\"item_id\":\"CR-1\",\"text\":\"검색\",\"item_type\":\"function\"}]}", now));
            results.saveAndFlush(RunResult.of(runId, AgentType.AGENT2, "a2", 2, ResultExecutionStatus.COMPLETED, List.of("a1"),
                    "{\"label\":\"IN_SCOPE\",\"evidence\":[]}", now));
        });
        when(identity.getProjectIdsOf(actor)).thenReturn(Set.of(projectId));
        when(identity.getMemberJoinedAt(actor)).thenReturn(now.minusDays(1));
        when(project.getProjectLabels(any())).thenReturn(Map.of(projectId, new ChangeProjectGateway.ProjectLabel(projectId, "프로젝트", "고객")));
        when(ai.getSupervisorView(actor, runId.toString())).thenReturn(supervisor());
        clearInvocations(identity, project, authorization, ai);
    }
    @AfterEach void cleanup() {
        // 고유 UUID로 만든 데이터만 삭제하며 기존 DB·볼륨은 보존한다.
        jdbc.update("delete from run_continuation where run_id = ?", runId);
        jdbc.update("delete from run_review_resolution where run_id = ?", runId);
        jdbc.update("delete from run_operation where run_id = ?", runId);
        jdbc.update("delete from run_input where run_id = ?", runId);
        jdbc.update("delete from run_coordination where run_id = ?", runId);
        jdbc.update("delete from run_result where run_id = ?", runId);
        jdbc.update("delete from analysis_run_agent where run_id = ?", runId);
        jdbc.update("delete from analysis_run where run_id = ?", runId);
        jdbc.update("delete from change_request_view where change_request_id in (?, ?)", crId, secondId);
        jdbc.update("update change_request set review_version_id = null where change_request_id in (?, ?)", crId, secondId);
        jdbc.update("delete from request_item where review_version_id = ?", reviewId);
        jdbc.update("delete from review_version where change_request_id in (?, ?)", crId, secondId);
        jdbc.update("delete from request_source where change_request_id in (?, ?)", crId, secondId);
        jdbc.update("delete from change_request where change_request_id in (?, ?)", crId, secondId);
    }
    SupervisorViewResponse supervisor() {
        return new SupervisorViewResponse("completed", null, null,
                new SupervisorViewResponse.RunStateSnapshot(runId.toString(), 2, "COMPLETED", Map.of(
                        "agent1", new SupervisorViewResponse.AgentState("COMPLETED", "a1", 1, false),
                        "agent2", new SupervisorViewResponse.AgentState("COMPLETED", "a2", 2, false))), List.of(), Map.of(), null);
    }
    void assertReleased() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }
    @Test @DisplayName("실제 지연 로딩을 거쳐 AI 항목 ID와 범위 분석을 보존한다")
    void preservesRequestItemMappingWithLazyAgents() {
        var detached = runs.findById(runId).orElseThrow();
        assertThat(org.hibernate.Hibernate.isInitialized(detached.getAgents())).isFalse();
        var response = bridge.getStatus(projectId, crId, actor);
        assertThat(response.items()).containsExactly(Map.of("item_id", "CR-1", "text", "검색", "item_type", "function", "request_item_id", itemId.toString()));
        assertThat(response.latestScopeAnalysis()).containsExactlyInAnyOrderEntriesOf(Map.of("label", "IN_SCOPE", "evidence", List.of()));
        assertThat(response.runId()).isEqualTo(runId);
    }
    @Test @DisplayName("답변 응답도 실제 agents 지연 로딩을 거쳐 요청 항목 ID를 채운다")
    void answerPreservesRequestItemMappingWithLazyAgents() {
        var detached = runs.findById(runId).orElseThrow();
        assertThat(org.hibernate.Hibernate.isInitialized(detached.getAgents())).isFalse();
        when(ai.answerSupervisor(eq(actor), eq(runId.toString()), any())).thenAnswer(call -> {
            assertReleased();
            return supervisor();
        });
        var response = bridge.answer(projectId, crId, actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest(
                        2, "answer-mapping-test", "question-1", "검색 허용", "provided"));
        assertThat(response.items()).containsExactly(Map.of("item_id", "CR-1", "text", "검색",
                "item_type", "function", "request_item_id", itemId.toString()));
        assertThat(response.latestScopeAnalysis()).containsExactlyInAnyOrderEntriesOf(
                Map.of("label", "IN_SCOPE", "evidence", List.of()));
        assertThat(response.runId()).isEqualTo(runId);
        assertReleased();
    }
    @Test @DisplayName("검토 요청의 AI 대기 중에도 활성 연결 없이 요청 항목 ID를 유지한다")
    void reviewReleasesConnectionsBeforeAiCalls() {
        var supervisor = supervisor();
        var current = new SupervisorViewResponse("waiting_final_review", null, null, supervisor.state(),
                List.of(), Map.of(), new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("version", "test"));
        when(ai.getSupervisorView(actor, runId.toString())).thenAnswer(call -> {
            assertReleased(); return current;
        });
        when(ai.reviewSupervisor(eq(actor), eq(runId.toString()), any())).thenAnswer(call -> {
            assertReleased(); return supervisor;
        });
        var response = bridge.review(projectId, crId, actor,
                new com.weave.run.dto.orchestration.OrchestrationDtos.ReviewRequest(2, "review-mapping-test", "approve"));
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().getFirst()).containsEntry("request_item_id", itemId.toString());
        assertReleased();
    }
    @Test @DisplayName("여러 검토 버전의 항목·페이지·이름표·신규 표시를 보존한다")
    void preservesListsAndNewFlagsWithLazyReviews() {
        var all = lists.getList(projectId, actor, new ChangeRequestListQuery(null, null, null, null, null, null, null, null));
        assertThat(all.items()).hasSize(2);
        assertThat(all.items()).allSatisfy(item -> assertThat(item.reviewVersionId()).isNotNull());
        var query = new ChangeRequestListQuery(null, null, null, null, null, null, 0, 1);
        var response = lists.getList(projectId, actor, query);
        assertThat(response.page()).isZero(); assertThat(response.size()).isEqualTo(1);
        assertThat(response.totalElements()).isEqualTo(2); assertThat(response.totalPages()).isEqualTo(2);
        assertThat(response.hasNext()).isTrue();
        var first = response.items().getFirst();
        assertThat(first.changeRequestId()).isEqualTo(crId); assertThat(first.reviewVersionId()).isEqualTo(reviewId);
        assertThat(first.items()).extracting(ChangeRequestListResponse.RequestItemResponse::requestItemId).containsExactly(itemId);
        assertThat(first.isNew()).isTrue();
        var workspace = lists.getWorkspaceList(actor, new WorkspaceChangeRequestListQuery(List.of(), null, null, null, 0, 1));
        assertThat(workspace.items().getFirst().request()).isEqualTo(first);
        assertThat(workspace.items().getFirst().projectName()).isEqualTo("프로젝트");
        assertThat(workspace.items().getFirst().customerName()).isEqualTo("고객");
        assertThat(workspace.totalElements()).isEqualTo(2);
        views.markViewed(projectId, crId, actor);
        assertThat(lists.getList(projectId, actor, query).items().getFirst().isNew()).isFalse();
    }
    @Test @DisplayName("빈 목록은 항목과 페이지 합계가 비어 있다")
    void returnsEmptyList() {
        var response = lists.getList(UUID.randomUUID(), actor, new ChangeRequestListQuery(null, null, null, null, null, null, null, null));
        assertThat(response.items()).isEmpty(); assertThat(response.totalElements()).isZero();
    }
    @Test @DisplayName("권한 실패 시 가입 시각과 프로젝트 이름표를 조회하지 않는다")
    void permissionFailureStopsList() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(identity).assertChangeRequestPermission(any(), any(), any());
        assertThatThrownBy(() -> lists.getWorkspaceList(actor, new WorkspaceChangeRequestListQuery(List.of(), null, null, null, null, null)))
                .isInstanceOf(BusinessException.class);
        verify(identity, never()).getMemberJoinedAt(any()); verifyNoInteractions(project);
    }
    @Test @DisplayName("이름표 실패는 항목 변환이 끝난 뒤 전달된다")
    void labelFailureFollowsItemMapping() {
        when(project.getProjectLabels(any())).thenAnswer(call -> {
            assertReleased();
            throw new IllegalStateException("이름표 실패");
        });
        assertThatThrownBy(() -> lists.getWorkspaceList(actor, new WorkspaceChangeRequestListQuery(List.of(), null, null, null, null, null)))
                .isInstanceOf(IllegalStateException.class).hasMessage("이름표 실패");
        var order = inOrder(identity, project);
        order.verify(identity).getProjectIdsOf(actor);
        order.verify(identity).assertChangeRequestPermission(eq(actor), eq(projectId), any());
        order.verify(identity).getMemberJoinedAt(actor);
        order.verify(project).getProjectLabels(any());
    }
    @Test @DisplayName("목록·상태 조회의 외부 호출 시 실제 트랜잭션과 Hikari 활성 연결이 없다")
    void gatewaysHoldNoConnections() {
        when(identity.getProjectIdsOf(actor)).thenAnswer(call -> { assertReleased(); return Set.of(projectId); });
        doAnswer(call -> { assertReleased(); return null; }).when(identity).assertChangeRequestPermission(any(), any(), any());
        when(identity.getMemberJoinedAt(actor)).thenAnswer(call -> { assertReleased(); return now.minusDays(1); });
        doAnswer(call -> { assertReleased(); return null; }).when(project).requireProject(any());
        when(project.getProjectLabels(any())).thenAnswer(call -> { assertReleased(); return Map.of(); });
        doAnswer(call -> { assertReleased(); return null; }).when(authorization).assertCanReadChangeRequest(any(), any());
        when(ai.getSupervisorView(any(), any())).thenAnswer(call -> { assertReleased(); return supervisor(); });
        lists.getList(projectId, actor, new ChangeRequestListQuery(null, null, null, null, null, null, null, null));
        lists.getWorkspaceList(actor, new WorkspaceChangeRequestListQuery(List.of(), null, null, null, null, null));
        bridge.getStatus(projectId, crId, actor);
    }
    /** 외부 응답과 dispatch 모드만 고정한다. 실제 쓰기 서비스는 mock으로 대체하지 않는다. */
    void stubExternalResponses(boolean async) {
        when(runProject.findCurrentRateCard(projectId)).thenAnswer(call -> {
            return Optional.of(new RunProjectGateway.RateCardView(rateCardId, now.toLocalDate().minusDays(1)));
        });
        when(runProject.findRateCardById(projectId, rateCardId)).thenAnswer(call -> {
            return Optional.of(new RunProjectGateway.RateCardView(rateCardId, now.toLocalDate().minusDays(1)));
        });
        when(runProject.getCurrentBaselineId(projectId)).thenAnswer(call -> { return baselineId; });
        when(runProject.getBaselineSummary(baselineId)).thenAnswer(call -> {
            return new RunProjectGateway.BaselineSummary(baselineId, now.toLocalDate().minusDays(1));
        });
        when(runProject.findCurrentImpactWorkbook(projectId)).thenAnswer(call -> { return Optional.empty(); });
        when(dispatcher.async()).thenReturn(async); // async()는 네트워크 호출이 아닌 로컬 분기 플래그다.
        doAnswer(call -> { assertContinuationSaved(); return null; }).when(dispatcher).dispatch(any(), any(), anyInt());
        when(ai.getSupervisorView(actor, runId.toString())).thenAnswer(call -> { return supervisor(); });
        when(ai.stepSupervisor(eq(actor), eq(runId.toString()), anyInt())).thenAnswer(call -> {
            return supervisor();
        });
        when(ai.executeSupervisor(eq(actor), eq(runId.toString()), anyInt())).thenAnswer(call -> {
            assertContinuationSaved(); return supervisor();
        });
    }

    void assertMapped(OrchestrationView response) {
        assertThat(response.runId()).isEqualTo(runId);
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().getFirst()).containsEntry("request_item_id", itemId.toString());
    }

    void assertContinuationSaved() {
        assertThat(jdbc.queryForObject("select actor_member_id from run_continuation where run_id = ?", UUID.class, runId))
                .isEqualTo(actor);
    }

    long revision() { return runs.findById(runId).orElseThrow().getStateRevision(); }

    SupervisorViewResponse ready() {
        var current = supervisor();
        return new SupervisorViewResponse("ready", null, null,
                new SupervisorViewResponse.RunStateSnapshot(runId.toString(), Math.toIntExact(revision()), "RUNNING", current.state().agents()),
                List.of(), Map.of(), null);
    }

    void prepareStartInputs() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var cr = requests.findById(crId).orElseThrow();
            em.persist(RequestSource.create(cr, "검색 요청 원문", "고객", "담당자", "EMAIL", now, "a".repeat(64), now, actor));
            em.persist(RunInput.of(runId, RunInput.REQUEST_INPUT, 1,
                    "{\"rate_card_id\":\"" + rateCardId + "\",\"agent1_input\":{}}", actor, "test-input", now));
            em.persist(RunInput.of(runId, RunInput.CALCULATION_CONTEXT, 1,
                    "{\"rate_card_id\":\"" + rateCardId + "\"}", actor, "test-context", now));
        });
    }

    void prepareImpactResults() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var run = runs.findById(runId).orElseThrow();
            run.startAgent(AgentType.AGENT2, now);
            run.applyCommit(AgentType.AGENT2, "a2", ResultExecutionStatus.COMPLETED, List.of("a1"), RunStatus.RUNNING, now);
            run.startAgent(AgentType.AGENT3, now);
            run.applyCommit(AgentType.AGENT3, "a3", ResultExecutionStatus.COMPLETED, List.of("a1", "a2"), RunStatus.WAITING_PM_REVIEW, now);
            results.save(RunResult.of(runId, AgentType.AGENT3, "a3", 1, ResultExecutionStatus.COMPLETED,
                    List.of("a1", "a2"), "{\"totals\":{}}", now));
        });
    }

    // 연결 점유 검사는 후속 이슈에서 다룬다(부하 테스트 대상 경로가 아님)
    @ParameterizedTest @ValueSource(booleans = {false, true})
    @DisplayName("시작은 기존 Run·입력 조회 뒤 동기 step 또는 비동기 dispatch에서 항목 ID를 유지한다")
    void startOrchestrationPreservesItemsAcrossDispatchModes(boolean async) {
        prepareStartInputs();
        stubExternalResponses(async);
        var before = revision();
        when(ai.createRun(eq(actor), any())).thenAnswer(call -> {
            return new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
                    .put("run_id", runId.toString()).put("state_revision", before);
        });
        assertMapped(bridge.startOrchestration(projectId, crId, actor, new TriggerRequest(null, false)));
        verify(ai).createRun(eq(actor), any());
        if (async) {
            verify(dispatcher).dispatch(actor, runId, Math.toIntExact(before));
            verify(ai, never()).stepSupervisor(any(), any(), anyInt());
            assertContinuationSaved();
        } else {
            verify(ai).stepSupervisor(actor, runId.toString(), Math.toIntExact(before));
            verify(dispatcher, never()).dispatch(any(), any(), anyInt());
        }
        assertThat(revision()).isEqualTo(before); // 기존 계산 컨텍스트가 같으므로 Run 리비전은 유지된다.
    }

    // 연결 점유 검사는 후속 이슈에서 다룬다(부하 테스트 대상 경로가 아님)
    @ParameterizedTest @ValueSource(booleans = {false, true})
    @DisplayName("재산정은 계산 컨텍스트·리비전을 저장하고 동기·비동기 응답의 항목 ID를 유지한다")
    void recalculatePersistsContextAndPreservesItems(boolean async) {
        stubExternalResponses(async);
        var before = revision();
        assertMapped(bridge.recalculateWithRateCard(projectId, crId, actor, new RecalculateRequest(null, "재산정 검사", true)));
        assertThat(revision()).isEqualTo(before + 1);
        var payload = jdbc.queryForObject("select payload from run_input where run_id = ? and kind = 'CALCULATION_CONTEXT'", String.class, runId);
        assertThat(payload).contains(rateCardId.toString(), "재산정 검사");
        assertContinuationSaved();
        if (async) verify(dispatcher).dispatch(actor, runId, Math.toIntExact(before + 1));
        else verify(ai).executeSupervisor(actor, runId.toString(), Math.toIntExact(before + 1));
    }

    // 연결 점유 검사는 후속 이슈에서 다룬다(부하 테스트 대상 경로가 아님)
    @ParameterizedTest @ValueSource(booleans = {false, true})
    @DisplayName("step은 동기 step과 비동기 continueRun 위임 모두 항목 ID를 유지한다")
    void stepPreservesItemsAcrossDispatchModes(boolean async) {
        stubExternalResponses(async);
        if (async) when(ai.getSupervisorView(actor, runId.toString())).thenAnswer(call -> {
            return ready();
        }).thenAnswer(call -> { return supervisor(); });
        var before = revision();
        assertMapped(bridge.step(projectId, crId, actor, Math.toIntExact(before)));
        if (async) {
            verify(ai, never()).stepSupervisor(any(), any(), anyInt());
            verify(dispatcher).dispatch(actor, runId, Math.toIntExact(before));
            assertContinuationSaved();
        } else verify(ai).stepSupervisor(actor, runId.toString(), Math.toIntExact(before));
    }

    // 연결 점유 검사는 후속 이슈에서 다룬다(부하 테스트 대상 경로가 아님)
    @Test @DisplayName("resume의 ready 응답은 continuation 저장 뒤 비동기 실행으로 이어지고 항목 ID를 유지한다")
    void resumeContinuesReadyResponseAndPreservesItems() {
        stubExternalResponses(true);
        var before = revision();
        when(ai.resumeSupervisor(eq(actor), eq(runId.toString()), any())).thenAnswer(call -> {
            return ready();
        });
        assertMapped(bridge.resume(projectId, crId, actor, new ResumeRequest(Math.toIntExact(before), "resume-test")));
        var order = inOrder(ai, dispatcher);
        order.verify(ai).resumeSupervisor(eq(actor), eq(runId.toString()), any());
        order.verify(dispatcher).dispatch(actor, runId, Math.toIntExact(before));
        order.verify(ai).getSupervisorView(actor, runId.toString());
        assertContinuationSaved();
    }

    // 연결 점유 검사는 후속 이슈에서 다룬다(부하 테스트 대상 경로가 아님)
    @Test @DisplayName("인자 없는 재분석은 상태·리비전을 갱신하고 동기 응답의 항목 ID를 유지한다")
    void reanalyzeWithoutRequestPersistsStateAndPreservesItems() {
        prepareImpactResults();
        stubExternalResponses(false);
        var before = revision();
        assertMapped(bridge.reanalyze(projectId, crId, actor));
        assertThat(runs.findById(runId).orElseThrow().getStatus()).isEqualTo(RunStatus.RUNNING);
        assertThat(revision()).isEqualTo(before + 1);
        verify(ai).executeSupervisor(actor, runId.toString(), Math.toIntExact(before + 1));
        assertContinuationSaved();
    }

    // 연결 점유 검사는 후속 이슈에서 다룬다(부하 테스트 대상 경로가 아님)
    @Test @DisplayName("조건부 항목 재분석은 항목을 검증·저장하고 비동기 응답의 항목 ID를 유지한다")
    void reanalyzeConditionalItemsPersistsSelectionAndPreservesItems() {
        prepareImpactResults();
        jdbc.update("update run_result set result_payload = ?::jsonb where run_id = ? and result_id = 'a1'",
                "{\"items\":[{\"item_id\":\"CR-1\",\"text\":\"검색\",\"item_type\":\"function\",\"intent\":\"confirmation\"}]}", runId);
        jdbc.update("update run_result set result_payload = ?::jsonb where run_id = ? and result_id = 'a2'",
                "{\"assessments\":[{\"item_id\":\"CR-1\",\"label\":\"out_of_scope\",\"evidence\":[{\"verified\":true}]}]}", runId);
        stubExternalResponses(true);
        var before = revision();
        assertMapped(bridge.reanalyze(projectId, crId, actor, new ReanalyzeRequest(List.of(itemId.toString()))));
        assertThat(revision()).isEqualTo(before + 1);
        assertThat(runs.findById(runId).orElseThrow().getStatus()).isEqualTo(RunStatus.RUNNING);
        var state = jdbc.queryForObject("select coordination_state::text from run_coordination where run_id = ?", String.class, runId);
        assertThat(state).contains("conditional_item_ids", "CR-1");
        verify(dispatcher).dispatch(actor, runId, Math.toIntExact(before + 1));
        assertContinuationSaved();
    }

    // 연결 점유 검사는 후속 이슈에서 다룬다(부하 테스트 대상 경로가 아님)
    @ParameterizedTest @ValueSource(booleans = {false, true})
    @DisplayName("continueRun의 idle 분기는 continuation 저장 뒤 동기·비동기 응답의 항목 ID를 유지한다")
    void continueRunPersistsContinuationAndPreservesItemsAcrossDispatchModes(boolean async) {
        stubExternalResponses(async);
        when(ai.getSupervisorView(actor, runId.toString())).thenAnswer(call -> {
            return ready();
        }).thenAnswer(call -> { return supervisor(); });
        var before = revision();
        assertMapped(bridge.continueRun(projectId, crId, actor));
        assertContinuationSaved();
        if (async) verify(dispatcher).dispatch(actor, runId, Math.toIntExact(before));
        else verify(ai).executeSupervisor(actor, runId.toString(), Math.toIntExact(before));
    }

    // 연결 점유 검사는 후속 이슈에서 다룬다(부하 테스트 대상 경로가 아님)
    @Test @DisplayName("continueRun의 사용자 입력 대기는 dispatch·저장 없이 항목 ID를 유지한다")
    void continueRunWaitingResponsePreservesItemsWithoutDispatch() {
        stubExternalResponses(true);
        when(ai.getSupervisorView(actor, runId.toString())).thenAnswer(call -> {
            return new SupervisorViewResponse("waiting_input", null, null,
                    new SupervisorViewResponse.RunStateSnapshot(runId.toString(), 2, "WAITING_INPUT", supervisor().state().agents()),
                    List.of(), Map.of(), null);
        });
        assertMapped(bridge.continueRun(projectId, crId, actor));
        verify(dispatcher, never()).dispatch(any(), any(), anyInt());
        verify(ai, never()).executeSupervisor(any(), any(), anyInt());
        assertThat(jdbc.queryForObject("select count(*) from run_continuation where run_id = ?", Integer.class, runId)).isZero();
    }

}
