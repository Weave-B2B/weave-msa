package com.weave.estimate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.dto.EstimateDtos.EstimateLineResponse;
import com.weave.estimate.dto.EstimateDtos.EstimateLineUpdateRequest;
import com.weave.estimate.dto.EstimateDtos.InternalApprovalResponse;
import com.weave.estimate.dto.InternalApprovalView;
import com.weave.estimate.entity.EstimateLine;
import com.weave.estimate.entity.InternalApproval;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.estimate.repository.EstimateLineRepository;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.estimate.service.EstimateService;
import com.weave.global.exception.BusinessException;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.estimate.integration.EstimateProjectGateway.JobRoleView;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.run.integration.RunAuthorizationGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@DataJpaTest
@org.springframework.test.context.ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({com.weave.run.service.RunContinuationStore.class,EstimateService.class, EstimateFacade.class,
        com.weave.run.service.RunStateService.class, com.weave.run.service.RunCoordinationService.class,
        com.weave.run.service.EstimateChangedListener.class,
        EstimatePersistenceIntegrationTest.Config.class})
class EstimatePersistenceIntegrationTest {

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(OffsetDateTime.parse("2026-11-12T10:00:00Z").toInstant(), ZoneOffset.UTC);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
        @Bean com.weave.run.config.InternalRunProperties runProperties() {
            return new com.weave.run.config.InternalRunProperties("test", 1048576);
        }
    }

    @Autowired
    private EstimateService estimateService;
    @Autowired
    private EstimateFacade estimateFacade;
    @Autowired
    private EstimateLineRepository estimateLineRepository;
    @Autowired
    private InternalApprovalRepository internalApprovalRepository;

    @MockitoBean
    private EstimateProjectGateway estimateProjectGateway;
    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;
    @MockitoBean
    private EstimateAuthorizationGateway estimateAuthorizationGateway;
    @MockitoBean
    private RunAuthorizationGateway runAuthorizationGateway;
    @MockitoBean
    private AgreementFacade agreementFacade;

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID projectId = UUID.randomUUID();
    private final UUID reviewVersionId = UUID.randomUUID();
    private final UUID requestItemId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID roleRateBeId = UUID.randomUUID();
    private final UUID jobRoleBeId = UUID.randomUUID();
    private RateCardSnapshot rateCard;

    @BeforeEach
    void setUp() {
        RoleRate beRate = new RoleRate(
                roleRateBeId, jobRoleBeId, "BE", "백엔드 개발자",
                BigDecimal.valueOf(400000), BigDecimal.valueOf(600000)
        );
        rateCard = new RateCardSnapshot(
                UUID.randomUUID(), BigDecimal.valueOf(8), List.of(beRate)
        );

        ReviewContext review = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(review);
        given(estimateProjectGateway.findCurrentRateCard(projectId)).willReturn(Optional.of(rateCard));
        given(estimateProjectGateway.findRateCardByRoleRateId(roleRateBeId)).willReturn(Optional.of(rateCard));
        given(estimateProjectGateway.getJobRolesByProject(projectId)).willReturn(List.of(
                new JobRoleView(jobRoleBeId, "BE", "백엔드 개발자")
        ));
    }


    @Test
    void preservesSelectedGradeOnMdEditAndPersistsAnExplicitGradeChange() {
        UUID seniorId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        RateCardSnapshot graded = new RateCardSnapshot(rateCard.rateCardVersionId(), BigDecimal.valueOf(8), List.of(
                new RoleRate(roleRateBeId, jobRoleBeId, "BE", "백엔드", BigDecimal.valueOf(400000),
                        BigDecimal.valueOf(600000), com.weave.estimate.dto.RateGrade.JUNIOR),
                new RoleRate(seniorId, jobRoleBeId, "BE", "백엔드", BigDecimal.valueOf(600000),
                        BigDecimal.valueOf(950000), com.weave.estimate.dto.RateGrade.SENIOR)));
        given(estimateProjectGateway.findCurrentRateCard(projectId)).willReturn(Optional.of(graded));
        given(estimateProjectGateway.findRateCardByRoleRateId(roleRateBeId)).willReturn(Optional.of(graded));
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(
                reviewVersionId, requestId, projectId, UUID.randomUUID(), List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "작업", "CHANGE", null, null, null, "CUSTOMER"))));
        given(changeRequestFacade.getRequestItemContext(requestItemId)).willReturn(new RequestItemContext(
                requestItemId, requestId, projectId, reviewVersionId, UUID.randomUUID(), null, UUID.randomUUID(), null));
        ObjectNode output = mapper.createObjectNode();
        ObjectNode estimate = output.putArray("estimates").addObject().put("status", "draft");
        ObjectNode rawLine = estimate.putArray("lines").addObject().put("task", "작업").put("role", "BE")
                .put("md", 1).put("grade", "JUNIOR").put("role_rate_id", roleRateBeId.toString());
        rawLine.putArray("item_ids").add(requestItemId.toString());
        var synced = estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorId).getFirst();
        assertThat(synced.roleRateId()).isEqualTo(roleRateBeId);
        UUID lineId = synced.estimateLineId();
        var mdEdit = estimateService.updateEstimateLine(lineId, new EstimateLineUpdateRequest(
                "작업", jobRoleBeId, null, new BigDecimal("1.5"), "", "공수 수정"), actorId);
        assertThat(mdEdit.roleRateId()).isEqualTo(roleRateBeId);
        assertThat(mdEdit.sellingRateSnapshot()).isEqualByComparingTo("600000");
        var gradeEdit = estimateService.updateEstimateLine(lineId, new EstimateLineUpdateRequest(
                "작업", jobRoleBeId, seniorId, new BigDecimal("1.5"), "", "등급 수정"), actorId);
        assertThat(gradeEdit.roleRateId()).isEqualTo(seniorId);
        assertThat(gradeEdit.sellingRateSnapshot()).isEqualByComparingTo("950000");
        estimateLineRepository.flush();
        entityManager.clear();
        assertThat(estimateLineRepository.findById(lineId).orElseThrow().getRoleRateId()).isEqualTo(seniorId);
    }

    @Test
    @DisplayName("실제 PostgreSQL DB에 산정 라인 동기화 -> PM 수정 -> 승인 확정 -> 잠금 검증 전체 라이프사이클 테스트")
    void fullEstimateLifecycle_persistedInPostgreSQL() {
        // 1. Agent 3 결과 수신 및 PostgreSQL에 EstimateLine 영속화
        ReviewItemsResponse itemsResponse = new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(), List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "항목 1", "CHANGE", null, null, null, "CUSTOMER"))
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(itemsResponse);

        ObjectNode a3Output = mapper.createObjectNode();
        ArrayNode estimates = a3Output.putArray("estimates");
        ObjectNode est = estimates.addObject();
        est.put("status", "draft");
        ArrayNode lines = est.putArray("lines");
        ObjectNode l1 = lines.addObject();
        l1.put("task", "실제 DB 저장 검증 작업");
        l1.put("role", "BE");
        l1.put("md", 2.5);
        l1.put("assumption", "기존 API를 사용합니다.");
        l1.putObject("effort_rule").put("kind", "general_test").put("id", "general_be_small").put("version", "test-v1");
        l1.putArray("item_ids").add(requestItemId.toString());

        List<EstimateLineResponse> synced = estimateService.syncEstimateLinesFromAgent3(reviewVersionId, a3Output, actorId);
        assertThat(synced).hasSize(1);
        UUID savedLineId = synced.get(0).estimateLineId();

        // 실제 DB 조회 검증
        estimateLineRepository.flush();
        entityManager.clear();
        List<EstimateLine> persistedLines = estimateLineRepository.findByRequestItemIdIn(List.of(requestItemId));
        assertThat(persistedLines).hasSize(1);
        assertThat(persistedLines.get(0).getTask()).isEqualTo("실제 DB 저장 검증 작업");
        assertThat(persistedLines.get(0).getEstimatedMd()).isEqualByComparingTo("2.5");
        assertThat(persistedLines.get(0).getEstimateStatus()).isEqualTo("DRAFT");
        assertThat(persistedLines.get(0).getEffortRule()).isEqualTo(synced.get(0).effortRule());
        assertThat(persistedLines.get(0).getEffortRule().id()).isEqualTo("general_be_small");

        // 2. PM이 라인 수정 (DRAFT 상태일 때 허용)
        given(changeRequestFacade.getRequestItemContext(requestItemId))
                .willReturn(new RequestItemContext(
                        requestItemId, UUID.randomUUID(), projectId, reviewVersionId, UUID.randomUUID(), null, UUID.randomUUID(), null
                ));

        EstimateLineUpdateRequest updateReq = new EstimateLineUpdateRequest(
                "수정된 작업 내용", jobRoleBeId, roleRateBeId, BigDecimal.valueOf(3.0), "공수 추가", "PM 직접 수정"
        );
        estimateService.updateEstimateLine(savedLineId, updateReq, actorId);

        EstimateLine afterUpdate = estimateLineRepository.findById(savedLineId).orElseThrow();
        assertThat(afterUpdate.getTask()).isEqualTo("수정된 작업 내용");
        assertThat(afterUpdate.getEstimatedMd()).isEqualByComparingTo("3.0");
        assertThat(afterUpdate.getEffortRule()).isEqualTo(synced.get(0).effortRule());
        l1.put("md", 4);
        l1.putObject("effort_rule").put("kind", "matched_test").put("id", "new_candidate").put("version", "test-v2");
        var preserved = estimateService.syncImpactAnalysisCandidate(reviewVersionId, a3Output, actorId);
        assertThat(preserved.applicationStatus().name()).isEqualTo("PRESERVED_PM_EDIT");
        assertThat(estimateService.getEstimateSummary(reviewVersionId, actorId).lines().getFirst().effortRule())
                .isEqualTo(synced.get(0).effortRule());

        // 3. PM 최종 승인 -> 라인 일괄 확정(CONFIRMED) 및 내부 결재 레코드 영속화
        UUID proposalVersionId = UUID.randomUUID();
        estimateFacade.confirmEstimateLines(reviewVersionId, actorId);

        InternalApprovalResponse approval = estimateFacade.createInternalApproval(
                proposalVersionId, actorId, actorId, "PM 승인", "hash-content-1234"
        );
        assertThat(approval.internalApprovalStatus()).isEqualTo("APPROVED");

        // DB에 CONFIRMED 상태로 반영되었는지 검증
        EstimateLine afterConfirm = estimateLineRepository.findById(savedLineId).orElseThrow();
        assertThat(afterConfirm.getEstimateStatus()).isEqualTo("CONFIRMED");

        // 4. 확정된 후 PM이 추가 수정을 시도하면 LINE_ALREADY_CONFIRMED 예외 발생
        assertThatThrownBy(() -> estimateService.updateEstimateLine(savedLineId, updateReq, actorId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.LINE_ALREADY_CONFIRMED));

        // 5. E파트 전달 시 requireApproved 검증 (해시 일치 시 통과, 불일치 시 차단)
        InternalApprovalView view = estimateFacade.requireApproved(
                approval.internalApprovalId(), proposalVersionId, "hash-content-1234"
        );
        assertThat(view.approved()).isTrue();

        assertThatThrownBy(() -> estimateFacade.requireApproved(
                approval.internalApprovalId(), proposalVersionId, "tampered-hash"
        )).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.APPROVAL_CONTENT_MISMATCH));
    }
    @Autowired private javax.sql.DataSource dataSource;
    @Autowired private jakarta.persistence.EntityManager entityManager;

    @Test
    void sharedLinksSurviveAnActualDatabaseReload() {
        UUID second = UUID.randomUUID();
        EstimateLine line = EstimateLine.create(requestItemId, roleRateBeId, jobRoleBeId, "공유", BigDecimal.ONE,
                BigDecimal.TEN, BigDecimal.TEN, "조건", "s".repeat(120), "DRAFT", actorId, OffsetDateTime.now());
        line.linkItems(List.of(requestItemId, second));
        UUID id = estimateLineRepository.saveAndFlush(line).getEstimateLineId();
        entityManager.clear();
        EstimateLine loaded = estimateLineRepository.findById(id).orElseThrow();
        assertThat(loaded.getLinkedItemIds()).containsExactlyInAnyOrder(requestItemId, second);
        assertThat(loaded.getSharedWorkKey()).hasSize(120);
    }

    private String migration(String name) throws Exception {
        try (var stream = getClass().getResourceAsStream("/db/manual/" + name)) {
            return new String(java.util.Objects.requireNonNull(stream).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Test
    void freshAndExistingSqlSchemasUseTheEntityColumnNamesAndPreserveRows() throws Exception {
        for (boolean legacy : List.of(false, true)) {
            try (var connection = dataSource.getConnection()) {
                connection.setAutoCommit(false);
                try (var statement = connection.createStatement()) {
                    String schema = "d_verify_" + UUID.randomUUID().toString().replace("-", "");
                    statement.execute("CREATE SCHEMA " + schema);
                    statement.execute("SET LOCAL search_path TO " + schema);
                    String ddl = migration("V20261112__d_estimate_tables.sql");
                    if (legacy) ddl = ddl.replace("proposal_version_id      UUID        NOT NULL,", "proposal_version_id      UUID        NOT NULL UNIQUE,")
                            .replace("requester_member_id", "approval_requester_id")
                            .replace("company_member_id", "approval_decided_by")
                            .replace("    linked_item_ids        JSONB NOT NULL DEFAULT '[]'::jsonb,", "");
                    statement.execute(ddl);
                    statement.execute("INSERT INTO estimate_line (estimate_line_id,request_item_id,job_role_id,task,estimated_md,"
                            + "internal_rate_snapshot,selling_rate_snapshot,estimate_status,created_at) VALUES ('"
                            + UUID.randomUUID() + "','" + requestItemId + "','" + jobRoleBeId
                            + "','preserved',1,10,20,'DRAFT',now())");
                    String upgrade = migration("V20261112__d_estimate_snapshot_upgrade.sql");
                    statement.execute(upgrade);
                    statement.execute(upgrade); // retry must be safe
                    try (var rs = statement.executeQuery("SELECT linked_item_ids->>0 FROM estimate_line WHERE task='preserved'")) {
                        assertThat(rs.next()).isTrue();
                        assertThat(rs.getString(1)).isEqualTo(requestItemId.toString());
                    }
                    try (var rs = statement.executeQuery("SELECT company_member_id, requester_member_id FROM internal_approval")) {
                        assertThat(rs.next()).isFalse();
                    }
                    UUID proposalId = UUID.randomUUID();
                    String insert = "INSERT INTO internal_approval (internal_approval_id, proposal_version_id, company_member_id,"
                            + "requester_member_id, internal_approval_status, requested_at) VALUES ('%s','" + proposalId
                            + "','" + actorId + "','" + actorId + "','APPROVED',now())";
                    statement.execute(insert.formatted(UUID.randomUUID()));
                    var point = connection.setSavepoint();
                    try {
                        statement.execute(insert.formatted(UUID.randomUUID()));
                        org.junit.jupiter.api.Assertions.fail("two active approvals must be rejected");
                    } catch (java.sql.SQLException expected) {
                        assertThat(expected.getSQLState()).isEqualTo("23505");
                        connection.rollback(point);
                    }
                    statement.execute("UPDATE internal_approval SET internal_approval_status='SUPERSEDED'");
                    statement.execute(insert.formatted(UUID.randomUUID()));
                    try (var rs = statement.executeQuery("SELECT count(*) FROM internal_approval")) {
                        rs.next(); assertThat(rs.getInt(1)).isEqualTo(2);
                    }
                } finally {
                    connection.rollback(); // only the isolated test schema is touched
                }
            }
        }
    }

    @Autowired private com.weave.run.service.RunStateService runState;
    @Autowired private com.weave.run.service.RunCoordinationService coordination;
    private UUID testRunId;
    private UUID testChangeRequestId;

    private void commitAgent(com.weave.run.entity.AgentType type, String resultId, ObjectNode payload) {
        var view = coordination.getCoordinatedRun(actorId, testRunId);
        var lease = coordination.acquireExecution(actorId, testRunId,
                new com.weave.run.dto.RunCoordinationDtos.AcquireExecutionRequest(type, view.state().stateRevision(),
                        "acquire-" + resultId, 600, false));
        List<String> upstream = type.prerequisites().stream().map(t -> view.state().agents().get(t.wire()).currentResultId()).toList();
        coordination.commitExecution(actorId, testRunId,
                new com.weave.run.dto.RunCoordinationDtos.FencedCommitRequest(type, lease.stateRevision(),
                        "commit-" + resultId, resultId, lease.executionToken(), com.weave.run.entity.ResultExecutionStatus.COMPLETED,
                        upstream, payload, com.weave.run.entity.RunStatus.RUNNING));
    }

    private ObjectNode prepareRealRunAndEdit() { return prepareRealRunAndEdit(false); }

    private ObjectNode prepareRealRunAndEdit(boolean reviewFirst) { return prepareRealRunAndEdit(reviewFirst, false); }

    private ObjectNode prepareRealRunAndEdit(boolean reviewFirst, boolean runItemIds) {
        testChangeRequestId = UUID.randomUUID();
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(new ReviewContext(
                reviewVersionId, projectId, UUID.randomUUID(), null, testChangeRequestId, 1, false));
        given(changeRequestFacade.getCurrentReviewItems(testChangeRequestId)).willReturn(
                new com.weave.changerequest.dto.CurrentReviewItems(testChangeRequestId, projectId, reviewVersionId, List.of(requestItemId)));
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(
                reviewVersionId, testChangeRequestId, projectId, UUID.randomUUID(), List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "작업", "function", null, null, null, "CUSTOMER"))));
        given(changeRequestFacade.getRequestItemContext(requestItemId)).willReturn(new RequestItemContext(
                requestItemId, testChangeRequestId, projectId, reviewVersionId, UUID.randomUUID(), null, UUID.randomUUID(), null));
        given(estimateProjectGateway.findRateCardById(projectId, rateCard.rateCardVersionId())).willReturn(Optional.of(rateCard));
        testRunId = runState.create(actorId, new com.weave.run.dto.RunDtos.CreateRunRequest(projectId, testChangeRequestId)).runId();
        ObjectNode a1 = mapper.createObjectNode();
        if (runItemIds) a1.putArray("items").addObject().put("item_id", "run-item-1").put("item_type", "function").put("text", "작업");
        commitAgent(com.weave.run.entity.AgentType.AGENT1, "a1", a1);
        String agentItemId = runItemIds ? "run-item-1" : requestItemId.toString();
        commitAgent(com.weave.run.entity.AgentType.AGENT2, "a2", mapper.createObjectNode());
        ObjectNode output = mapper.createObjectNode();
        output.put("contract_version", "agent3-run/1"); output.put("status", "IMPACT_DRAFT_READY");
        output.putObject("source").put("rate_card_id", rateCard.rateCardVersionId().toString())
                .put("a1_result_id", "a1").put("a2_result_id", "a2").put("rate_hash", "fixed");
        ObjectNode estimate = output.putArray("estimates").addObject();
        estimate.put("status", "draft"); estimate.put("rate_card_id", rateCard.rateCardVersionId().toString());
        estimate.putArray("item_ids").add(agentItemId);
        ObjectNode line = estimate.putArray("lines").addObject();
        line.put("task", "작업"); line.put("role", "BE"); line.put("md", 2.0); line.put("assumption", "조건");
        line.putArray("item_ids").add(agentItemId);
        estimate.putObject("totals").put("price", 1200000).put("cost", 800000);
        if (reviewFirst) output.putObject("documents").putObject("agreement").put("body", "이전 검토 문서 2MD");
        commitAgent(com.weave.run.entity.AgentType.AGENT3, "impact", output);
        if (reviewFirst) {
            long revision = coordination.getCoordinatedRun(actorId, testRunId).state().stateRevision();
            coordination.requestFinalReview(actorId, testRunId, new com.weave.run.dto.RunCoordinationDtos.RequestFinalReviewRequest(
                    revision, "initial-review", bundle(output, "impact")));
        }
        UUID id = estimateLineRepository.findByRequestItemId(requestItemId).get(0).getEstimateLineId();
        estimateService.updateEstimateLine(id, new EstimateLineUpdateRequest("작업", jobRoleBeId, roleRateBeId,
                BigDecimal.valueOf(3), "조건", "PM 수정"), actorId);
        return output;
    }

    private com.weave.run.dto.RunCoordinationDtos.ReviewBundleView bundle(ObjectNode output, String result) {
        return new com.weave.run.dto.RunCoordinationDtos.ReviewBundleView(
                java.util.Map.of("agent1", "a1", "agent2", "a2", "agent3", result),
                coordination.payloadFingerprint(output.path("documents")));
    }

    @Test
    void pmPatchAutomaticallyRevisesRunAndInvalidatesOldDocuments() throws Exception {
        prepareRealRunAndEdit(true);
        var view = coordination.getCoordinatedRun(actorId, testRunId);
        assertThat(view.state().status()).isEqualTo(com.weave.run.entity.RunStatus.WAITING_PM_REVIEW);
        String editedId = view.state().agents().get("agent3").currentResultId();
        assertThat(editedId).startsWith("agent3-pm-");
        var edited = runResultRepository.findByRunIdAndResultId(testRunId, editedId).orElseThrow();
        var raw = mapper.readTree(edited.getResultPayload());
        assertThat(raw.path("estimates").path(0).path("lines").path(0).path("md").decimalValue()).isEqualByComparingTo("3");
        assertThat(raw.path("source").path("pm_edit_id").asText()).isEqualTo(editedId);
        assertThat(raw.path("documents").isEmpty()).isFalse();
        assertThat(view.reviewBundle()).isNotNull();
        assertThat(edited.getEditedBy()).isEqualTo(actorId);
        UUID lineId = estimateLineRepository.findByRequestItemId(requestItemId).get(0).getEstimateLineId();
        estimateService.updateEstimateLine(lineId, new EstimateLineUpdateRequest("작업", jobRoleBeId, roleRateBeId,
                BigDecimal.valueOf(3), "조건", "PM 수정"), actorId);
        var replay = coordination.getCoordinatedRun(actorId, testRunId);
        assertThat(replay.state().stateRevision()).isEqualTo(view.state().stateRevision());
        assertThat(replay.state().agents().get("agent3").currentResultId()).isEqualTo(editedId);
    }

    @Test
    void pmPatchMatchesAgentRunItemIdsToReviewItems() throws Exception {
        prepareRealRunAndEdit(false, true);
        String editedId = coordination.getCoordinatedRun(actorId, testRunId).state().agents().get("agent3").currentResultId();
        assertThat(editedId).startsWith("agent3-pm-");
        var raw = mapper.readTree(runResultRepository.findByRunIdAndResultId(testRunId, editedId).orElseThrow().getResultPayload());
        assertThat(raw.path("estimates").path(0).path("item_ids").path(0).asText()).isEqualTo("run-item-1");
        assertThat(raw.path("estimates").path(0).path("lines").path(0).path("md").decimalValue()).isEqualByComparingTo("3");
    }

@Test
    void regeneratedExactPmSnapshotReachesFinalApprovalWithoutChangingTheReviewedText() throws Exception {
        prepareRealRunAndEdit();
        String editedId = coordination.getCoordinatedRun(actorId, testRunId).state().agents().get("agent3").currentResultId();
        ObjectNode updated = (ObjectNode) mapper.readTree(runResultRepository.findByRunIdAndResultId(testRunId, editedId)
                .orElseThrow().getResultPayload());
        UUID id = estimateLineRepository.findByRequestItemId(requestItemId).get(0).getEstimateLineId();
        ((ObjectNode) updated.path("estimates").path(0).path("lines").path(0)).put("md", 3.0);
        ((ObjectNode) updated.path("estimates").path(0).path("totals")).put("price", 1800000).put("cost", 1200000);
        String body = "최신 견적: 3 MD, 1,800,000원. 고객 협의 전 초안";
        updated.putObject("documents").putObject("agreement").put("body", body);
        commitAgent(com.weave.run.entity.AgentType.AGENT3, "regenerated", updated);
        var reviewBundle = bundle(updated, "regenerated");
        long revision = coordination.getCoordinatedRun(actorId, testRunId).state().stateRevision();
        coordination.requestFinalReview(actorId, testRunId,
                new com.weave.run.dto.RunCoordinationDtos.RequestFinalReviewRequest(revision, "review", reviewBundle));
        UUID proposalId = UUID.randomUUID();
        given(agreementFacade.createProposalVersion(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(actorId)))
                .willAnswer(i -> {
                    com.weave.agreement.dto.AgreementDtos.ProposalCreateRequest req = i.getArgument(0);
                    assertThat(req.proposalText()).isEqualTo(body);
                    assertThat(req.proposedAmount()).isEqualByComparingTo("1800000");
                    return new com.weave.agreement.dto.AgreementDtos.ProposalResponse(proposalId, reviewVersionId, 1,
                            req.proposalText(), req.proposedAmount(), "KRW", "a".repeat(64), null, null, OffsetDateTime.now(), actorId);
                });
        revision = coordination.getCoordinatedRun(actorId, testRunId).state().stateRevision();
        var receipt = coordination.finalReviewDecision(actorId, testRunId,
                new com.weave.run.dto.RunCoordinationDtos.FinalReviewDecisionRequest(revision, "approve", reviewBundle, null, "approve"));
        assertThat(receipt.status()).isEqualTo(com.weave.run.entity.RunStatus.COMPLETED);
        entityManager.flush(); entityManager.clear();
        var line = estimateLineRepository.findById(id).orElseThrow();
        assertThat(line.getEstimateStatus()).isEqualTo("CONFIRMED");
        assertThat(line.getEstimateEditReason()).isEqualTo("PM 수정");
        // RunCoordinationService 최종 승인 처리(#121): "견적 v1은 초안(DRAFT) 상태로만 생성하고, 수신자·유효기간 입력 후 별도 내부 확인·승인을 거친다."
        // 그래서 최종 승인 직후에는 내부 승인이 없다.
        assertThat(internalApprovalRepository.findByProposalVersionId(proposalId)).isEmpty();
    }

    @Autowired private com.weave.run.repository.RunResultRepository runResultRepository;

    @Test
    void reapprovalKeepsOldApprovalHistoryAndOnlyOneActiveApproval() {
        UUID proposalId = UUID.randomUUID();
        EstimateLine line = EstimateLine.create(requestItemId, roleRateBeId, jobRoleBeId, "작업", BigDecimal.ONE,
                BigDecimal.valueOf(400000), BigDecimal.valueOf(600000), "조건", "DRAFT", actorId, OffsetDateTime.now());
        estimateLineRepository.saveAndFlush(line);
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(), List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "작업", "function", null, null, null, "CUSTOMER"))));
        var old = estimateFacade.createInternalApproval(proposalId, actorId, actorId, "최초 승인", "a".repeat(64));
        given(agreementFacade.getProposalForApproval(proposalId, actorId)).willReturn(new com.weave.agreement.dto.AgreementDtos.ProposalResponse(
                proposalId, reviewVersionId, 1, "새 문안", BigDecimal.valueOf(600000), "KRW", "b".repeat(64), null, null, OffsetDateTime.now(), actorId));
        estimateFacade.invalidateProposalApproval(proposalId);
        var approved = estimateService.approveProposal(proposalId,
                new com.weave.estimate.dto.EstimateDtos.ApprovalRequest("b".repeat(64), "문안 재승인"), actorId);
        entityManager.flush(); entityManager.clear();
        assertThat(internalApprovalRepository.findById(old.internalApprovalId()).orElseThrow().getInternalApprovalStatus()).isEqualTo("SUPERSEDED");
        assertThat(internalApprovalRepository.findByProposalVersionIdIn(List.of(proposalId))).hasSize(2);
        assertThat(internalApprovalRepository.findByProposalVersionId(proposalId).orElseThrow().getInternalApprovalId()).isEqualTo(approved.internalApprovalId());
        assertThat(estimateService.approveProposal(proposalId,
                new com.weave.estimate.dto.EstimateDtos.ApprovalRequest("b".repeat(64), "응답 재시도"), actorId).internalApprovalId())
                .isEqualTo(approved.internalApprovalId());
        assertThat(internalApprovalRepository.findByProposalVersionIdIn(List.of(proposalId))).hasSize(2);
    }

    @Test void twoHourNonbillableEditRoundTripsAndKeepsInternalCost() {
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(reviewVersionId,UUID.randomUUID(),projectId,UUID.randomUUID(),List.of(),List.of(new ReviewItemsResponse.Item(requestItemId,UUID.randomUUID(),"검토 항목","CHANGE",null,null,null,"CUSTOMER"))));
        var line=estimateLineRepository.saveAndFlush(EstimateLine.create(requestItemId,roleRateBeId,jobRoleBeId,"검토 작업",BigDecimal.ONE,
                new BigDecimal("400000"),new BigDecimal("600000"),"가정","DRAFT",actorId,OffsetDateTime.now()));
        given(changeRequestFacade.getRequestItemContext(requestItemId)).willReturn(new RequestItemContext(requestItemId,UUID.randomUUID(),projectId,reviewVersionId,UUID.randomUUID(),null));
        estimateService.updateEstimateLine(line.getEstimateLineId(),new EstimateLineUpdateRequest("검토 작업",jobRoleBeId,roleRateBeId,new BigDecimal("0.25"),"가정","PM 비청구 조정",false),actorId);
        estimateLineRepository.flush();entityManager.clear();
        var stored=estimateLineRepository.findById(line.getEstimateLineId()).orElseThrow();
        assertThat(stored.isBillable()).isFalse();assertThat(stored.getEstimatedMd()).isEqualByComparingTo("0.25");
        var summary=estimateService.getEstimateSummary(reviewVersionId,actorId);
        assertThat(summary.totalPrice()).isZero();assertThat(summary.totalCost()).isEqualByComparingTo("100000");
    }

    @Test void supervisorProjectionRetainsTwoHourNonbillablePmWork() throws Exception {
        prepareRealRunAndEdit();
        UUID lineId=estimateLineRepository.findByRequestItemId(requestItemId).getFirst().getEstimateLineId();
        estimateService.updateEstimateLine(lineId,new EstimateLineUpdateRequest("작업",jobRoleBeId,roleRateBeId,new BigDecimal("0.25"),"조건","비청구 검토",false),actorId);
        var view=coordination.getCoordinatedRun(actorId,testRunId);
        var result=runResultRepository.findByRunIdAndResultId(testRunId,view.state().agents().get("agent3").currentResultId()).orElseThrow();
        var output=mapper.readTree(result.getResultPayload());
        var line=output.path("estimates").path(0).path("lines").path(0);
        assertThat(line.path("md").decimalValue()).isEqualByComparingTo("0.25");assertThat(line.path("billable").asBoolean()).isFalse();
        assertThat(output.path("estimates").path(0).path("totals").path("price").asLong()).isZero();
        assertThat(output.path("estimates").path(0).path("totals").path("cost").asLong()).isEqualTo(100000);
    }

    @Test void manualDraftBeforeFirstAgent3ResultDoesNotFabricateSupervisorCompletion() {
        testChangeRequestId=UUID.randomUUID();
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(new ReviewContext(reviewVersionId,projectId,UUID.randomUUID(),null,testChangeRequestId,1,false));
        given(changeRequestFacade.getCurrentReviewItems(testChangeRequestId)).willReturn(new com.weave.changerequest.dto.CurrentReviewItems(testChangeRequestId,projectId,reviewVersionId,List.of(requestItemId)));
        testRunId=runState.create(actorId,new com.weave.run.dto.RunDtos.CreateRunRequest(projectId,testChangeRequestId)).runId();
        coordination.applyEstimateEdit(reviewVersionId,actorId,"PM 수동 초안");
        assertThat(coordination.getCoordinatedRun(actorId,testRunId).state().agents().get("agent3").currentResultId()).isNull();
    }

}
