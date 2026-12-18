package com.weave.agreement;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.domain.ChargeType;
import com.weave.agreement.domain.CommercialDecision;
import com.weave.agreement.domain.CustomerResponseStatus;
import com.weave.agreement.domain.DeliveryChannel;
import com.weave.agreement.dto.AgreementDtos.*;
import com.weave.agreement.dto.AgreementView;
import com.weave.agreement.entity.AgreementItem;
import com.weave.agreement.entity.ChangeAgreement;
import com.weave.agreement.entity.CustomerResponse;
import com.weave.agreement.entity.DeliveryRecord;
import com.weave.agreement.entity.ProposalVersion;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.agreement.repository.AgreementItemRepository;
import com.weave.agreement.repository.ChangeAgreementRepository;
import com.weave.agreement.repository.CustomerResponseRepository;
import com.weave.agreement.repository.DeliveryRecordRepository;
import com.weave.agreement.repository.ProposalVersionRepository;
import com.weave.agreement.service.AgreementService;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.estimate.integration.EstimateProjectGateway.JobRoleView;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import com.weave.estimate.dto.EstimateDtos.ApprovalRequest;
import com.weave.estimate.dto.EstimateDtos.EstimateLineUpdateRequest;
import com.weave.estimate.entity.EstimateLine;
import com.weave.estimate.entity.InternalApproval;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.estimate.repository.EstimateLineRepository;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.estimate.service.EstimateService;
import com.weave.global.exception.BusinessException;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunCoordinationDtos.*;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunStatus;
import com.weave.run.repository.RunResultRepository;
import com.weave.run.service.EstimateChangedListener;
import com.weave.run.service.RunCoordinationService;
import com.weave.run.service.RunStateService;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.facade.ScopeFacade;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

/**
 * [Agent 3 / D / E 연계 통합 검증]
 * 1. AI 서버의 실제 Pydantic 스키마(Agent1Output, Agent2RunOutput, Agent3RunOutput)와 100% 일치하는 계약 데이터 입력
 * 2. PM 견적 수정 -> 총괄 문서 재생성 -> E 초안 수정 -> 이전 승인 무효화(SUPERSEDED) 차단 -> 재승인 -> 전달 라이프사이클
 * 3. A 기준선 생성 실패 시 원자적 롤백 & PostgreSQL uk_agreement_item_stable_key 제약 직접 위반 검증
 */
@org.springframework.test.context.TestPropertySource(properties={"app.calc.policy-status=CONFIRMED", "app.calc.require-confirmed-policy=true"})
@DataJpaTest
@org.springframework.test.context.ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({com.weave.run.service.RunContinuationStore.class,
        RunStateService.class, RunCoordinationService.class,
        EstimateService.class, EstimateFacade.class, com.weave.estimate.service.EstimateCalculationService.class,
        AgreementService.class, AgreementFacade.class,
        EstimateChangedListener.class,
        RunCoordinationToAgreementIntegrationTest.Config.class
})
class RunCoordinationToAgreementIntegrationTest {

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(OffsetDateTime.parse("2026-11-13T10:00:00Z").toInstant(), ZoneOffset.UTC);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        InternalRunProperties internalRunProperties() {
            return new InternalRunProperties("test-token", 1024 * 1024);
        }
    }

    @Autowired
    private RunStateService runStateService;
    @Autowired
    private RunCoordinationService coordinationService;
    @Autowired
    private EstimateService estimateService;
    @Autowired private com.weave.estimate.service.EstimateCalculationService calculationService;
    @Autowired
    private EstimateFacade estimateFacade;
    @Autowired
    private AgreementService agreementService;
    @Autowired
    private AgreementFacade agreementFacade;

    @Autowired
    private EstimateLineRepository estimateLineRepository;
    @Autowired
    private InternalApprovalRepository internalApprovalRepository;
    @Autowired
    private ProposalVersionRepository proposalRepository;
    @Autowired
    private DeliveryRecordRepository deliveryRepository;
    @Autowired
    private CustomerResponseRepository customerResponseRepository;
    @Autowired
    private ChangeAgreementRepository agreementRepository;
    @Autowired
    private AgreementItemRepository agreementItemRepository;
    @Autowired
    private RunResultRepository resultRepository;
    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    @MockitoBean
    private ChangeIdentityGateway changeIdentityGateway;
    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;
    @MockitoBean
    private ChangeProjectGateway changeProjectGateway;
    @MockitoBean
    private EstimateProjectGateway estimateProjectGateway;
    @MockitoBean
    private EstimateAuthorizationGateway estimateAuthorizationGateway;
    @MockitoBean
    private RunAuthorizationGateway runAuthorizationGateway;
    @MockitoBean
    private AiAnalysisFacade aiAnalysisFacade;
    @MockitoBean
    private ScopeFacade scopeFacade;
    @Autowired
    private ApplicationEventPublisher events;

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID actorId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID companyId = UUID.randomUUID();
    private final UUID changeRequestId = UUID.randomUUID();
    private final UUID reviewVersionId = UUID.randomUUID();
    private final UUID baselineId = UUID.randomUUID();
    private final UUID requestItemId = UUID.randomUUID();
    private final UUID stableItemKey = UUID.randomUUID();
    private final UUID rateCardId = UUID.randomUUID();
    private final UUID jobRoleId = UUID.randomUUID();
    private final UUID roleRateId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId))
                .willReturn(new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of(requestItemId)));

        given(changeRequestFacade.getReviewContext(reviewVersionId))
                .willReturn(new ReviewContext(reviewVersionId, projectId, baselineId,
                        OffsetDateTime.parse("2026-11-13T09:00:00Z"), changeRequestId, 1, true));

        given(changeRequestFacade.getReviewItems(reviewVersionId))
                .willReturn(new ReviewItemsResponse(reviewVersionId, changeRequestId, projectId, baselineId, List.of(),
                        List.of(new ReviewItemsResponse.Item(requestItemId, stableItemKey, "결제 연동 추가",
                                "CHANGE", null, null, null, "CUSTOMER"))));

        given(changeRequestFacade.getRequestItemContext(requestItemId))
                .willReturn(new RequestItemContext(
                        requestItemId, stableItemKey, projectId, reviewVersionId, baselineId,
                        OffsetDateTime.now(), changeRequestId, OffsetDateTime.now()
                ));

        given(changeProjectGateway.findMembershipContext(projectId))
                .willReturn(Optional.of(new ChangeProjectGateway.ProjectMembershipContext(projectId, companyId)));
        given(changeProjectGateway.createBaselineFromAgreement(any())).willAnswer(invocation -> {
            ChangeProjectGateway.AgreementBaselineCommand command = invocation.getArgument(0);
            UUID newBaselineId = UUID.randomUUID();
            OffsetDateTime changedAt = OffsetDateTime.parse("2026-11-13T10:00:00Z");
            events.publishEvent(new ChangeProjectGateway.BaselineChangedEvent(command.projectId(),
                    command.previousBaselineId(), newBaselineId, 2, command.requestedBy(), changedAt));
            return new ChangeProjectGateway.BaselineCreationResult(newBaselineId, 2,
                    command.previousBaselineId(), command.agreementDocumentVersionId(), changedAt);
        });

        given(scopeFacade.getConfirmedJudgments(reviewVersionId))
                .willReturn(List.of(new ConfirmedJudgmentView(requestItemId, stableItemKey, UUID.randomUUID(),
                        ScopeStatus.OUT_OF_SCOPE, "과업 범위 외 판단", null, OffsetDateTime.now())));

        given(estimateProjectGateway.getJobRolesByProject(projectId))
                .willReturn(List.of(new JobRoleView(jobRoleId, "BE", "BE")));

        // 단가표 Stubbing (BE = 700,000 KRW/MD, 원가 = 500,000 KRW/MD)
        RateCardSnapshot rateCard = new RateCardSnapshot(
                rateCardId, BigDecimal.valueOf(8), List.of(new RoleRate(
                        roleRateId, jobRoleId, "BE", "BE",
                        BigDecimal.valueOf(500000), BigDecimal.valueOf(700000)
                ))
        );
        given(estimateProjectGateway.findCurrentRateCard(projectId)).willReturn(Optional.of(rateCard));
        given(estimateProjectGateway.findRateCardById(projectId, rateCardId)).willReturn(Optional.of(rateCard));
        given(estimateProjectGateway.findRateCardByRoleRateId(roleRateId)).willReturn(Optional.of(rateCard));
    }

    // =========================================================================
    // 실제 AI Pydantic 스키마(schemas.py, run_agent3_payload.py)와 100% 일치하는 페이로드 빌더
    // =========================================================================

    private ObjectNode buildRealAgent1Output() {
        ObjectNode a1 = mapper.createObjectNode();
        a1.putObject("context")
                .put("project_id", projectId.toString())
                .put("case_id", changeRequestId.toString())
                .put("request_revision", 1);
        a1.putObject("meta")
                .put("schema_version", "0.3.0")
                .put("result_id", "a1-res");
        a1.putArray("questions");
        a1.put("status", "READY"); // schemas.py: A1Status = Literal["READY", "NEEDS_INPUT", "ERROR"]
        ArrayNode items = a1.putArray("items");
        ObjectNode item = items.addObject();
        item.put("item_id", requestItemId.toString())
                .put("case_id", changeRequestId.toString())
                .put("display_no", "R1")
                .put("item_type", "function")
                .put("intent", "change_request")
                .put("text", "결제 연동 추가")
                .put("source", "ai")
                .put("inferred", false);
        item.putArray("spans").addObject().put("start", 0).put("end", 8).put("text", "결제 연동 추가");
        item.putArray("feature_candidates");
        a1.putArray("duplicates");
        return a1;
    }

    private ObjectNode buildRealAgent2Output() {
        ObjectNode a2 = mapper.createObjectNode();
        a2.putObject("context")
                .put("project_id", projectId.toString())
                .put("case_id", changeRequestId.toString())
                .put("request_revision", 1)
                .put("baseline_id", baselineId.toString());
        a2.putObject("meta")
                .put("schema_version", "0.3.0")
                .put("result_id", "a2-res");
        a2.putArray("questions");
        a2.put("status", "READY_FOR_REVIEW"); // schemas.py: A2Status = Literal["READY_FOR_REVIEW", ...]
        ArrayNode assessments = a2.putArray("assessments");
        ObjectNode ass = assessments.addObject();
        ass.put("item_id", requestItemId.toString())
                .put("label", "out_of_scope") // ScopeLabel
                .put("rationale", "기존 계약 산출물에 미포함된 결제 모듈 추가 개발");
        ArrayNode evArray = ass.putArray("evidence");
        evArray.addObject()
                .put("doc_id", "SOW-01")
                .put("doc_version", "1.0")
                .put("section_id", "SEC-3")
                .put("extraction_version", "pdftotext-layout-v1")
                .put("quote", "결제 시스템은 별도 협의한다")
                .put("role", "basis")
                .put("match_type", "direct");
        ass.putArray("missing_info");
        ass.putArray("uncertainties");
        return a2;
    }

    private ObjectNode buildRealAgent3Output(double md, long cost, long price, String body) {
        return buildRealAgent3Output("PG 결제 연동 백엔드 모듈 개발", "기존 PG사 연동 모듈 재사용", md, cost, price, body);
    }

    private ObjectNode buildRealAgent3Output(String task, String assumption, double md, long cost, long price, String body) {
        ObjectNode a3 = mapper.createObjectNode();
        a3.put("contract_version", "agent3-run/1");
        a3.putObject("context")
                .put("project_id", projectId.toString())
                .put("case_id", changeRequestId.toString())
                .put("request_revision", 1);
        a3.putObject("meta")
                .put("schema_version", "0.3.0")
                .put("result_id", "a3-res");
        a3.putArray("questions");
        a3.put("status", "IMPACT_DRAFT_READY"); // schemas.py: A3Status

        ArrayNode estimates = a3.putArray("estimates");
        ObjectNode est = estimates.addObject();
        est.putArray("item_ids").add(requestItemId.toString());
        est.put("status", "draft"); // schemas.py: Estimate.status = Literal["draft", "not_estimable"]

        ArrayNode lines = est.putArray("lines");
        ObjectNode line = lines.addObject();
        line.put("task", task);
        line.putArray("item_ids").add(requestItemId.toString());
        line.put("role", "BE"); // schemas.py: Role = Literal["PM", "UX", "FE", "BE", "QA"]
        line.put("md", md);
        line.put("assumption", assumption);
        line.putNull("shared_work_key");

        ObjectNode totals = est.putObject("totals");
        totals.put("md", md);
        totals.putObject("md_by_role").put("BE", md);
        totals.put("cost", cost);
        totals.put("price", price);
        totals.put("margin", price > 0 ? (double) (price - cost) / price : 0.0);
        totals.put("currency", "KRW");
        totals.put("vat_included", false);
        totals.put("rate_card_id", rateCardId.toString());

        est.put("totals_source", "calc_cost");
        ObjectNode schedule = est.putObject("schedule");
        schedule.put("business_days", md);
        schedule.putArray("basis");
        schedule.putArray("assumptions");
        schedule.put("reason", "BE 개발 공수 기준 산정");
        est.put("rate_card_id", rateCardId.toString());

        ObjectNode documents = a3.putObject("documents");
        ObjectNode agreementDoc = documents.putObject("agreement");
        agreementDoc.put("result_id", "a3-doc-1");
        agreementDoc.put("impact_result_id", "a3-res");
        agreementDoc.put("a2_result_id", "a2-res");
        agreementDoc.put("status", "customer_unagreed_draft");
        agreementDoc.put("model", "mock-llm-v1");
        agreementDoc.put("subject", "PG 결제 연동 고객 제안서");
        agreementDoc.put("body", body);

        ObjectNode source = a3.putObject("source");
        source.put("a1_result_id", "a1-res");
        source.put("a2_result_id", "a2-res");
        source.putArray("answer_ids");
        source.put("rate_card_id", rateCardId.toString());
        source.putObject("quote_links");
        source.put("rate_hash", "0".repeat(64));
        source.put("effort_hash", "1".repeat(64));

        a3.put("review_required", true);
        a3.put("billing_authorized", false);
        var calculation = calculationService.calculate(new com.weave.estimate.dto.CalculationDtos.CalculationRequest(
            rateCardId.toString(), projectId.toString(), List.of(new com.weave.estimate.dto.CalculationDtos.LineInput(
                "E1L1", "BE", BigDecimal.valueOf(md), null, null)),
            new com.weave.estimate.dto.CalculationDtos.AdjustmentsInput("CONFIRMED_NONE", null, null, null), null));
        ObjectNode pricing = mapper.valueToTree(calculation.pricing());
        calculation.snapshot().forEach((k,v)->pricing.set(k,mapper.valueToTree(v)));
        a3.set("pricing", pricing); a3.set("schedule_detail", mapper.valueToTree(calculation.schedule()));
        a3.put("contract_version", "agent3-run/2");
        return a3;
    }

    // =========================================================================
    // 테스트 1: 실제 AI 스키마 계약 데이터 기반 E2E 완주
    // =========================================================================

    @Test
    @DisplayName("1. 실제 AI Pydantic 스키마 계약 일치: Agent 1~3 정규 페이로드로 Run -> 산정적재 -> PM승인 -> E협의안 -> 고객승인 -> 기준선 발행 완주")
    void test1_completeEndToEndPipelineWithRealAiSchemas() throws Exception {
        // Step 1: Run 생성
        RunStateView runView = runStateService.create(actorId, new CreateRunRequest(projectId, changeRequestId));
        UUID runId = runView.runId();

        // Step 2: Agent 1 & 2 커밋 (실제 스키마: status=READY, READY_FOR_REVIEW)
        ExecutionReceiptView leaseA1 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT1, 0L, "op-acq-a1", 600, false));
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT1, 1L, "op-com-a1", "a1-res", leaseA1.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of(), buildRealAgent1Output(), RunStatus.RUNNING));

        ExecutionReceiptView leaseA2 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT2, 2L, "op-acq-a2", 600, false));
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT2, 3L, "op-com-a2", "a2-res", leaseA2.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res"), buildRealAgent2Output(), RunStatus.RUNNING));

        // Step 3: Agent 3 커밋 (실제 스키마: status=IMPACT_DRAFT_READY, draft, Totals 필수필드 완비)
        ExecutionReceiptView leaseA3 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT3, 4L, "op-acq-a3", 600, false));
        ObjectNode a3Payload = buildRealAgent3Output(5.0, 2500000L, 3500000L, "PG 결제 모듈 연동 추가 개발에 관한 최종 고객 협의안입니다.");
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT3, 5L, "op-com-a3", "a3-res", leaseA3.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res", "a2-res"), a3Payload, RunStatus.RUNNING));

        // DB에 estimate_line 자동 적재 확인
        List<EstimateLine> savedLines = estimateLineRepository.findByRequestItemId(requestItemId);
        assertThat(savedLines).hasSize(1);
        assertThat(savedLines.get(0).getSellingRateSnapshot().multiply(savedLines.get(0).getEstimatedMd()))
                .isEqualByComparingTo(BigDecimal.valueOf(3500000));

        // Step 4: PM 최종 승인
        String docFingerprint = coordinationService.payloadFingerprint(a3Payload.path("documents"));
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "a1-res", "agent2", "a2-res", "agent3", "a3-res"),
                docFingerprint
        );
        coordinationService.requestFinalReview(actorId, runId, new RequestFinalReviewRequest(6L, "op-review", bundle));
        coordinationService.finalReviewDecision(actorId, runId, new FinalReviewDecisionRequest(7L, "op-approve", bundle, "PM", "approve"));

        // E 제안서 초안 생성 확인 (내부 승인은 별도 절차로 진행)
        ProposalVersion generatedProposal = proposalRepository.findByReviewVersionIdOrderByProposalVersionNoDesc(reviewVersionId).get(0);
        assertThat(internalApprovalRepository.findByProposalVersionIdIn(List.of(generatedProposal.getProposalVersionId()))).isEmpty();
        var generatedApprovalResp = estimateService.createInternalApproval(
                generatedProposal.getProposalVersionId(), actorId, actorId, "PM 최종 승인",
                generatedProposal.getProposalContentHash());
        InternalApproval generatedApproval = internalApprovalRepository.findById(generatedApprovalResp.internalApprovalId()).orElseThrow();
        assertThat(generatedApproval.getApprovedContentHash()).isEqualTo(generatedProposal.getProposalContentHash());

        // Step 5: E-06 전달 및 동결
        DeliveryResponse delivery = agreementService.recordDelivery(
                generatedProposal.getProposalVersionId(),
                new DeliveryCreateRequest(generatedApproval.getInternalApprovalId(), "lead@client.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달"),
                actorId);
        assertThat(proposalRepository.findById(generatedProposal.getProposalVersionId()).orElseThrow().getFrozenAt()).isNotNull();

        // Step 6: E-08 고객 승인 및 A-18 기준선 발행
        UUID docVerId = UUID.randomUUID();
        CustomerResponseView respView = agreementService.recordResponse(
                delivery.deliveryRecordId(),
                new CustomerResponseCreateRequest(
                        CustomerResponseStatus.APPROVED, "승인합니다", "고객총괄", "이사", OffsetDateTime.now(), List.of(),
                        new FinalAgreementInput(projectId, docVerId, baselineId, CommercialDecision.PAID,
                                BigDecimal.valueOf(3500000), "KRW", true, true,
                                List.of(new AgreementItemInput(requestItemId, "합의범위", BigDecimal.valueOf(3500000), ChargeType.PAID)))),
                actorId);

        assertThat(respView.status()).isEqualTo(CustomerResponseStatus.APPROVED);
        ArgumentCaptor<ChangeProjectGateway.AgreementBaselineCommand> cmdCaptor = ArgumentCaptor.forClass(ChangeProjectGateway.AgreementBaselineCommand.class);
        verify(changeProjectGateway).createBaselineFromAgreement(cmdCaptor.capture());
        assertThat(cmdCaptor.getValue().changeAgreementId()).isEqualTo(respView.finalAgreement().changeAgreementId());
    }

    // =========================================================================
    // 테스트 2: PM 견적 수정 -> 총괄 문서 재생성 -> E 수정 -> 승인 무효화 -> 재승인 -> 전달
    // =========================================================================

    @Test
    @DisplayName("2. PM 견적수정 -> 문서재생성 -> E문안수정 -> 이전승인차단 -> 재승인 -> 고객전달 전체 라이프사이클 검증")
    void test2_pmEditAndRegenerateReapprovalToDeliveryLifecycle() throws Exception {
        // Step 1: 최초 Run & Agent 1~3 완료 (3,500,000 KRW)
        RunStateView runView = runStateService.create(actorId, new CreateRunRequest(projectId, changeRequestId));
        UUID runId = runView.runId();

        ExecutionReceiptView leaseA1 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT1, 0L, "op-acq-a1", 600, false));
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT1, 1L, "op-com-a1", "a1-res", leaseA1.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of(), buildRealAgent1Output(), RunStatus.RUNNING));

        ExecutionReceiptView leaseA2 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT2, 2L, "op-acq-a2", 600, false));
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT2, 3L, "op-com-a2", "a2-res", leaseA2.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res"), buildRealAgent2Output(), RunStatus.RUNNING));

        ExecutionReceiptView leaseA3 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT3, 4L, "op-acq-a3", 600, false));
        ObjectNode a3Initial = buildRealAgent3Output(5.0, 2500000L, 3500000L, "초기 제안 문안");
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT3, 5L, "op-com-a3", "a3-res", leaseA3.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res", "a2-res"), a3Initial, RunStatus.RUNNING));

        // Step 2: PM이 산정 라인 수정 (5.0 MD -> 4.0 MD: 판매가 2,800,000 KRW, 원가 2,000,000 KRW)
        EstimateLine line = estimateLineRepository.findByRequestItemId(requestItemId).get(0);
        estimateService.updateEstimateLine(line.getEstimateLineId(),
                new EstimateLineUpdateRequest("PM 협의 감축", jobRoleId, roleRateId, BigDecimal.valueOf(4.0), "SDK 재사용률 상향", "요구사항 단순화"),
                actorId);

        // Run에 수정 스냅샷 반영 및 documents 무효화 확인
        CoordinatedRunView afterEdit = coordinationService.getCoordinatedRun(actorId, runId);
        String editedResultId = afterEdit.state().agents().get("agent3").currentResultId();
        assertThat(editedResultId).isNotEqualTo("a3-res");

        // Step 3: 총괄 에이전트가 수정된 견적(4.0 MD, 2,800,000 KRW)으로 문서를 재생성하여 커밋
        long rev = afterEdit.state().stateRevision();
        ExecutionReceiptView leaseRegen = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT3, rev, "op-acq-regen", 600, false));
        ObjectNode a3Regenerated = buildRealAgent3Output("PM 협의 감축", "SDK 재사용률 상향", 4.0, 2000000L, 2800000L, "수정된 280만원 반영 협의안입니다.");
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT3, leaseRegen.stateRevision(), "op-regen", "a3-regen-res", leaseRegen.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res", "a2-res"), a3Regenerated, RunStatus.RUNNING));

        // Step 4: PM 최종 승인 -> 2,800,000 KRW로 E 협의안 및 D 승인 생성
        CoordinatedRunView afterCommit = coordinationService.getCoordinatedRun(actorId, runId);
        long revApprove = afterCommit.state().stateRevision();
        String regenFingerprint = coordinationService.payloadFingerprint(a3Regenerated.path("documents"));
        ReviewBundleView regenBundle = new ReviewBundleView(
                Map.of("agent1", "a1-res", "agent2", "a2-res", "agent3", "a3-regen-res"),
                regenFingerprint
        );
        coordinationService.requestFinalReview(actorId, runId, new RequestFinalReviewRequest(revApprove, "op-rev-regen", regenBundle));
        coordinationService.finalReviewDecision(actorId, runId, new FinalReviewDecisionRequest(revApprove + 1, "op-app-regen", regenBundle, "PM", "approve"));

        ProposalVersion p1 = proposalRepository.findByReviewVersionIdOrderByProposalVersionNoDesc(reviewVersionId).get(0);
        assertThat(p1.getProposedAmount()).isEqualByComparingTo(BigDecimal.valueOf(2800000));
        assertThat(internalApprovalRepository.findByProposalVersionId(p1.getProposalVersionId())).isEmpty();
        var approval1Resp = estimateService.createInternalApproval(
                p1.getProposalVersionId(), actorId, actorId, "PM 최종 승인", p1.getProposalContentHash());
        InternalApproval approval1 = internalApprovalRepository.findById(approval1Resp.internalApprovalId()).orElseThrow();
        assertThat(approval1.getInternalApprovalStatus()).isEqualTo("APPROVED");

        // Step 5: E 협의안 초안 문안을 수정 (PATCH) -> 기존 승인 무효화 (SUPERSEDED)
        ProposalResponse updatedP1 = agreementService.updateDraft(p1.getProposalVersionId(),
                new ProposalUpdateRequest("고객사 요청 문안 소폭 가감", BigDecimal.valueOf(2800000), "KRW"), actorId);

        // 이전 승인이 SUPERSEDED로 바뀌었는지 확인
        InternalApproval supersededApproval = internalApprovalRepository.findById(approval1.getInternalApprovalId()).orElseThrow();
        assertThat(supersededApproval.getInternalApprovalStatus()).isEqualTo("SUPERSEDED");

        // Step 6: 무효화된 이전 승인 ID로 전달(E-06) 시도시 거부 검증
        assertThatThrownBy(() -> agreementService.recordDelivery(p1.getProposalVersionId(),
                new DeliveryCreateRequest(approval1.getInternalApprovalId(), "client@a.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달"), actorId))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", EstimateErrorCode.NOT_APPROVED);

        // Step 7: D파트 문안 재승인 API 호출 (신규 contentHash로 승인)
        var reapproved = estimateService.approveProposal(p1.getProposalVersionId(),
                new ApprovalRequest(updatedP1.contentHash(), "문안 수정 검토 승인"), actorId);

        assertThat(reapproved.internalApprovalId()).isNotNull();
        assertThat(reapproved.internalApprovalStatus()).isEqualTo("APPROVED");

        // Step 8: 신규 승인 ID로 전달(E-06) 성공 및 동결 완주!
        DeliveryResponse successfulDelivery = agreementService.recordDelivery(p1.getProposalVersionId(),
                new DeliveryCreateRequest(reapproved.internalApprovalId(), "client@a.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "최종 전달"), actorId);

        assertThat(successfulDelivery.deliveryRecordId()).isNotNull();
        ProposalVersion frozenFinal = proposalRepository.findById(p1.getProposalVersionId()).orElseThrow();
        assertThat(frozenFinal.getFrozenAt()).isNotNull();
    }

    // =========================================================================
    // 테스트 4: 계산식 v1 — PM 수정 후 pricing 재생성, 옛 스냅샷 거부, 협의안 금액 = 공급가액
    // =========================================================================

    @Test
    @DisplayName("4. 계산식 v1: PM 수정 시 pricing을 같은 계산기로 재생성하고, 옛 공급가액이 남은 결과는 거부하며, 협의안 금액은 공급가액과 일치")
    void test4_calcV1PricingStaysConsistentAcrossPmEditCommitAndProposal() throws Exception {
        RunStateView runView = runStateService.create(actorId, new CreateRunRequest(projectId, changeRequestId));
        UUID runId = runView.runId();
        ExecutionReceiptView leaseA1 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT1, 0L, "c-acq-a1", 600, false));
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT1, 1L, "c-com-a1", "a1-res", leaseA1.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of(), buildRealAgent1Output(), RunStatus.RUNNING));
        ExecutionReceiptView leaseA2 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT2, 2L, "c-acq-a2", 600, false));
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT2, 3L, "c-com-a2", "a2-res", leaseA2.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res"), buildRealAgent2Output(), RunStatus.RUNNING));
        ExecutionReceiptView leaseA3 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT3, 4L, "c-acq-a3", 600, false));
        ObjectNode a3Initial = buildRealAgent3Output(5.0, 2500000L, 3500000L, "초기 제안 문안");
        a3Initial.put("contract_version", "agent3-run/2");
        a3Initial.putObject("plan_detail").put("formula_version", "schedule-v1")
                .putObject("plan").put("estimated_end_date", "2026-12-01").put("impact_business_days", 2);

        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT3, 5L, "c-com-a3", "a3-res", leaseA3.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res", "a2-res"), a3Initial, RunStatus.RUNNING));

        // 요약 조회: 공급가액·부가세·총액이 같은 계산기로 채워진다.
        var summary = estimateService.getEstimateSummary(reviewVersionId, actorId);
        assertThat(summary.totalPrice()).isEqualByComparingTo("3500000");
        assertThat(summary.supplyAmount()).isEqualByComparingTo("3500000");
        assertThat(summary.vat()).isEqualByComparingTo("350000");
        assertThat(summary.grandTotal()).isEqualByComparingTo("3850000");
        assertThat(summary.scheduleDays()).isNull();
        assertThat(summary.estimatedCompletionDate()).isNull();

        // PM 수정(5.0 → 4.0 MD): 새 결과의 pricing은 옛 값이 아니라 재계산 값이어야 한다.
        EstimateLine line = estimateLineRepository.findByRequestItemId(requestItemId).get(0);
        estimateService.updateEstimateLine(line.getEstimateLineId(),
                new EstimateLineUpdateRequest("PM 협의 감축", jobRoleId, roleRateId, BigDecimal.valueOf(4.0), "SDK 재사용률 상향", "요구사항 단순화"),
                actorId);
        CoordinatedRunView afterEdit = coordinationService.getCoordinatedRun(actorId, runId);
        String editedResultId = afterEdit.state().agents().get("agent3").currentResultId();
        com.fasterxml.jackson.databind.JsonNode edited = mapper.readTree(
                resultRepository.findByRunIdAndResultId(runId, editedResultId).orElseThrow().getResultPayload());
        assertThat(edited.path("contract_version").asText()).isEqualTo("agent3-run/2");
        assertThat(edited.path("pricing").path("supply_amount").asLong()).isEqualTo(2800000L);
        assertThat(edited.path("pricing").path("vat_amount").asLong()).isEqualTo(280000L);
        assertThat(edited.path("pricing").path("total_with_vat").asLong()).isEqualTo(3080000L);
        assertThat(edited.path("pricing").path("supply_delta").asLong()).isEqualTo(-700000L);
        assertThat(edited.path("pricing").path("md_delta").asText()).isEqualTo("-1");
        assertThat(edited.path("pricing").path("calculated_by").asText()).isEqualTo(actorId.toString());
        assertThat(edited.path("schedule_detail").path("work_business_days_by_role").path("BE").asInt()).isEqualTo(4);
        assertThat(edited.path("schedule_detail").path("estimated_end_date").isNull()).isTrue();
        // 엑셀 기반 일정은 새 공수로 다시 만들 수 없으므로 비우고 재산정을 안내한다(옛 완료일이 남지 않음).
        assertThat(edited.path("plan_detail").path("plan").isNull()).isTrue();
        assertThat(edited.path("plan_detail").path("unavailable_reason").asText()).contains("다시 계산");

        // 문서 재생성 커밋에 옛 공급가액(350만 원)이 남아 있으면 최종 승인 단계에서 거부한다.
        long rev = afterEdit.state().stateRevision();
        ExecutionReceiptView leaseRegen = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT3, rev, "c-acq-regen", 600, false));
        ObjectNode stale = buildRealAgent3Output("PM 협의 감축", "SDK 재사용률 상향", 4.0, 2000000L, 2800000L, "수정된 280만원 반영 협의안입니다.");
        stale.put("contract_version", "agent3-run/2");
        ((ObjectNode) stale.path("pricing")).put("formula_version", "calc-v1").put("total_md", "4")
                .put("supply_amount", 3500000L).put("vat_amount", 350000L).put("total_with_vat", 3850000L);
        assertThatThrownBy(() -> estimateFacade.assertMatchesAgent3(reviewVersionId, stale, actorId))
                .isInstanceOf(BusinessException.class);

        ObjectNode regenerated = stale.deepCopy();
        ((ObjectNode) regenerated.path("pricing")).put("supply_amount", 2800000L).put("vat_amount", 280000L)
                .put("total_with_vat", 3080000L);
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT3, leaseRegen.stateRevision(), "c-regen", "a3-regen-res", leaseRegen.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res", "a2-res"), regenerated, RunStatus.RUNNING));
        CoordinatedRunView afterCommit = coordinationService.getCoordinatedRun(actorId, runId);
        long revApprove = afterCommit.state().stateRevision();
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "a1-res", "agent2", "a2-res", "agent3", "a3-regen-res"),
                coordinationService.payloadFingerprint(regenerated.path("documents")));
        coordinationService.requestFinalReview(actorId, runId, new RequestFinalReviewRequest(revApprove, "c-rev", bundle));
        coordinationService.finalReviewDecision(actorId, runId, new FinalReviewDecisionRequest(revApprove + 1, "c-app", bundle, "PM", "approve"));

        // 협의안 금액 = 계산식 v1 공급가액(VAT 별도) = AI 결과의 supply_amount = DB 라인 재계산 값
        ProposalVersion proposal = proposalRepository.findByReviewVersionIdOrderByProposalVersionNoDesc(reviewVersionId).get(0);
        assertThat(proposal.getProposedAmount()).isEqualByComparingTo(BigDecimal.valueOf(2800000));
        UUID proposalId=proposal.getProposalVersionId();
        entityManager.flush(); entityManager.clear();
        assertThat(proposalRepository.findById(proposalId).orElseThrow().getCalculationSnapshotHash())
                .isEqualTo(regenerated.path("pricing").path("input_hash").asText());
        assertThat(estimateService.getEstimateSummary(reviewVersionId, actorId).supplyAmount())
                .isEqualByComparingTo(proposal.getProposedAmount());
    }

    @Test
    @DisplayName("5. 경비·할인 저장 후 공수 수정에도 조정값을 유지하고, 오래된 수정 요청을 거절한다")
    void test5_adjustmentsSurvivePmEditAndReapprovalUsesSupplyAmount() throws Exception {
        UUID runId = runStateService.create(actorId,new CreateRunRequest(projectId,changeRequestId)).runId();
        var a1=coordinationService.acquireExecution(actorId,runId,new AcquireExecutionRequest(AgentType.AGENT1,0L,"p-a1",600,false));
        coordinationService.commitExecution(actorId,runId,new FencedCommitRequest(AgentType.AGENT1,a1.stateRevision(),"p-c1","a1-res",a1.executionToken(),ResultExecutionStatus.COMPLETED,List.of(),buildRealAgent1Output(),RunStatus.RUNNING));
        var a2=coordinationService.acquireExecution(actorId,runId,new AcquireExecutionRequest(AgentType.AGENT2,2L,"p-a2",600,false));
        coordinationService.commitExecution(actorId,runId,new FencedCommitRequest(AgentType.AGENT2,a2.stateRevision(),"p-c2","a2-res",a2.executionToken(),ResultExecutionStatus.COMPLETED,List.of("a1-res"),buildRealAgent2Output(),RunStatus.RUNNING));
        var a3=coordinationService.acquireExecution(actorId,runId,new AcquireExecutionRequest(AgentType.AGENT3,4L,"p-a3",600,false));
        coordinationService.commitExecution(actorId,runId,new FencedCommitRequest(AgentType.AGENT3,a3.stateRevision(),"p-c3","a3-res",a3.executionToken(),ResultExecutionStatus.COMPLETED,List.of("a1-res","a2-res"),buildRealAgent3Output(5,2500000,3500000,"초안"),RunStatus.RUNNING));
        var original=estimateService.getEstimateSummary(reviewVersionId,actorId);
        var adjustments=new com.weave.estimate.dto.CalculationDtos.AdjustmentsInput("ENTERED",
            List.of(new com.weave.estimate.dto.CalculationDtos.ExpenseInput("API",new BigDecimal("100000"),true,new BigDecimal("100000"),null,null)),
            List.of(new com.weave.estimate.dto.CalculationDtos.SeparateItemInput("라이선스",new BigDecimal("200000"),new BigDecimal("150000"))),
            new com.weave.estimate.dto.CalculationDtos.DiscountInput(new BigDecimal("100000"),null));
        var edit=new com.weave.estimate.dto.CalculationDtos.PricingEdit(original.pricing().path("input_hash").asText(),adjustments,"PM 조정");
        var updated=estimateService.updatePricing(reviewVersionId,edit,actorId);
        assertThat(updated.supplyAmount()).isEqualByComparingTo("3700000");
        assertThatThrownBy(()->estimateService.updatePricing(reviewVersionId,edit,actorId)).isInstanceOf(BusinessException.class);
        var line=estimateLineRepository.findByRequestItemId(requestItemId).get(0);
        estimateService.updateEstimateLine(line.getEstimateLineId(),new EstimateLineUpdateRequest(line.getTask(),jobRoleId,roleRateId,new BigDecimal("4"),line.getAssumptions(),"공수 감축"),actorId);
        var after=estimateService.getEstimateSummary(reviewVersionId,actorId);
        assertThat(after.totalPrice()).isEqualByComparingTo("2800000");
        assertThat(after.supplyAmount()).isEqualByComparingTo("3000000");
        assertThat(after.grandTotal()).isEqualByComparingTo("3300000");
        var run=coordinationService.getCoordinatedRun(actorId,runId);
        ObjectNode raw=(ObjectNode) mapper.readTree(resultRepository.findByRunIdAndResultId(runId,run.state().agents().get("agent3").currentResultId()).orElseThrow().getResultPayload());
        assertThat(raw.path("documents").isEmpty()).isFalse();
        assertThat(raw.path("pricing").path("discount_amount").asLong()).isEqualTo(100000L);
        assertThat(raw.path("pricing").path("supply_amount").asLong()).isEqualTo(3000000L);
        // E draft text changes can be reapproved against the supply amount, not the labor subtotal.
        var proposal=agreementService.createVersion(new ProposalCreateRequest(reviewVersionId,"조정 견적",after.supplyAmount(),"KRW"),actorId);
        var approved=estimateService.approveProposal(proposal.proposalVersionId(),new ApprovalRequest(proposal.contentHash(),"검토"),actorId);
        assertThat(approved.internalApprovalStatus()).isEqualTo("APPROVED");
    }

    // =========================================================================
    // 테스트 3: A 기준선 실패 시 원자적 롤백 & DB UNIQUE 제약 직접 위반 검증
    // =========================================================================

    @Test
    @DisplayName("3. A 기준선 생성 실패 시 E파트 트랜잭션 전체 롤백 및 PostgreSQL UNIQUE 제약 직접 위반 검증")
    void test3_atomicRollbackOnBaselineFailureAndDbUniqueConstraint() {
        // Step 1: 기본 협의안 생성 및 전달
        ProposalResponse proposal = agreementService.createVersion(
                new ProposalCreateRequest(reviewVersionId, "제안안", BigDecimal.valueOf(1000000), "KRW"), actorId);
        InternalApproval approval = internalApprovalRepository.save(
                InternalApproval.createApproved(proposal.proposalVersionId(), actorId, actorId, "승인", proposal.contentHash(), OffsetDateTime.now()));

        DeliveryResponse delivery = agreementService.recordDelivery(proposal.proposalVersionId(),
                new DeliveryCreateRequest(approval.getInternalApprovalId(), "pm@c.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달"), actorId);

        // Step 2: A-18 기준선 생성 시 강제 예외 주입
        doThrow(new RuntimeException("A 기준선 저장소 S3/DB 연결 일시 오류"))
                .when(changeProjectGateway).createBaselineFromAgreement(any());

        FinalAgreementInput finalAgreementInput = new FinalAgreementInput(
                projectId, UUID.randomUUID(), baselineId, CommercialDecision.PAID,
                BigDecimal.valueOf(1000000), "KRW", false, false,
                List.of(new AgreementItemInput(requestItemId, "범위", BigDecimal.valueOf(1000000), ChargeType.PAID)));

        CustomerResponseCreateRequest responseReq = new CustomerResponseCreateRequest(
                CustomerResponseStatus.APPROVED, "승인", "고객", null, OffsetDateTime.now(), List.of(), finalAgreementInput);

        // Step 3: 고객 승인 시 예외 발생 확인
        assertThatThrownBy(() -> agreementService.recordResponse(delivery.deliveryRecordId(), responseReq, actorId))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("A 기준선 저장소");

        // 트랜잭션이 rollback-only로 마크되었는지 확인
        assertThat(TestTransaction.isFlaggedForRollback()).isTrue();

        // 현재 테스트 트랜잭션을 물리적으로 롤백 종료하고 새 트랜잭션을 시작하여 DB 롤백 검증
        TestTransaction.end();
        TestTransaction.start();

        assertThat(agreementRepository.findAll()).isEmpty();
        assertThat(agreementItemRepository.findAll()).isEmpty();
        assertThat(customerResponseRepository.findAll()).isEmpty();

        // Step 4: DB UNIQUE 제약조건 직접 위반 검증 (uk_agreement_item_stable_key)
        // 새 트랜잭션에서 기본 레코드 준비
        ProposalResponse proposal2 = agreementService.createVersion(
                new ProposalCreateRequest(reviewVersionId, "제안안2", BigDecimal.valueOf(1000000), "KRW"), actorId);
        InternalApproval approval2 = internalApprovalRepository.save(
                InternalApproval.createApproved(proposal2.proposalVersionId(), actorId, actorId, "승인", proposal2.contentHash(), OffsetDateTime.now()));
        DeliveryResponse delivery2 = agreementService.recordDelivery(proposal2.proposalVersionId(),
                new DeliveryCreateRequest(approval2.getInternalApprovalId(), "pm@c.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달"), actorId);

        // 애플리케이션 검증을 우회하여 동일한 stable_item_key를 가진 2개의 AgreementItem을 DB에 직접 영속화 시도
        CustomerResponse rawResponse = customerResponseRepository.save(
                CustomerResponse.create(deliveryRepository.findById(delivery2.deliveryRecordId()).orElseThrow(),
                        CustomerResponseStatus.APPROVED, "승인", "고객", null, OffsetDateTime.now(), actorId, OffsetDateTime.now()));

        ChangeAgreement agr1 = agreementRepository.save(
                ChangeAgreement.create(rawResponse, projectId, null, baselineId, CommercialDecision.PAID,
                        BigDecimal.valueOf(1000000), "KRW", false, false, OffsetDateTime.now(), actorId));

        agreementItemRepository.saveAndFlush(
                AgreementItem.create(agr1, requestItemId, stableItemKey, "범위1", BigDecimal.valueOf(1000000), ChargeType.PAID));

        // 동일 stableItemKey로 두 번째 저장 시도 -> PostgreSQL 고유 제약조건 위반 (DataIntegrityViolationException)
        assertThatThrownBy(() -> {
            agreementItemRepository.saveAndFlush(
                    AgreementItem.create(agr1, UUID.randomUUID(), stableItemKey, "범위2", BigDecimal.valueOf(1000000), ChargeType.PAID));
        }).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("6. 부가세 등 상업 조건(updatePricing) 변경은 Run 상태·문서·일정을 건드리지 않고 최종 승인까지 일관되게 동작한다")
    void test6_commercialTermsUpdateDoesNotResetRunAndAllowsFinalApproval() throws Exception {
        UUID runId = runStateService.create(actorId, new CreateRunRequest(projectId, changeRequestId)).runId();
        var a1 = coordinationService.acquireExecution(actorId, runId, new AcquireExecutionRequest(AgentType.AGENT1, 0L, "v-a1", 600, false));
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT1, a1.stateRevision(), "v-c1", "a1-res", a1.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of(), buildRealAgent1Output(), RunStatus.RUNNING));
        var a2 = coordinationService.acquireExecution(actorId, runId, new AcquireExecutionRequest(AgentType.AGENT2, 2L, "v-a2", 600, false));
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT2, a2.stateRevision(), "v-c2", "a2-res", a2.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res"), buildRealAgent2Output(), RunStatus.RUNNING));
        var a3 = coordinationService.acquireExecution(actorId, runId, new AcquireExecutionRequest(AgentType.AGENT3, 4L, "v-a3", 600, false));
        ObjectNode a3Initial = buildRealAgent3Output(5.0, 2500000L, 3500000L, "초기 제안 문안");
        a3Initial.put("contract_version", "agent3-run/2");
        a3Initial.putObject("plan_detail").put("formula_version", "schedule-v1")
                .putObject("plan").put("estimated_end_date", "2026-12-01").put("impact_business_days", 2);
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT3, a3.stateRevision(), "v-c3", "a3-res", a3.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res", "a2-res"), a3Initial, RunStatus.RUNNING));

        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "a1-res", "agent2", "a2-res", "agent3", "a3-res"),
                coordinationService.payloadFingerprint(a3Initial.path("documents")));
        coordinationService.requestFinalReview(actorId, runId, new RequestFinalReviewRequest(6L, "v-rev", bundle));

        var before = estimateService.getEstimateSummary(reviewVersionId, actorId);
        var vatInclusive = new com.weave.estimate.dto.CalculationDtos.AdjustmentsInput(
                "NOT_ENTERED", null, null, null, null, "INCLUSIVE");
        var updated = estimateService.updatePricing(
                reviewVersionId,
                new com.weave.estimate.dto.CalculationDtos.PricingEdit(
                        before.pricing().path("input_hash").asText(), vatInclusive, "PM 상업 조건 변경"),
                actorId);

        assertThat(updated.grandTotal()).isEqualByComparingTo("3500000");
        assertThat(updated.supplyAmount()).isEqualByComparingTo("3181818");
        assertThat(updated.vat()).isEqualByComparingTo("318182");

        // Run 상태(WAITING_PM_REVIEW)·일정은 유지되고, Agent3 PM 리비전·문서·reviewBundle은 새 상업 조건으로 갱신된다.
        CoordinatedRunView runAfterVat = coordinationService.getCoordinatedRun(actorId, runId);
        assertThat(runAfterVat.state().status()).isEqualTo(RunStatus.WAITING_PM_REVIEW);
        String editedResultId = runAfterVat.state().agents().get("agent3").currentResultId();
        assertThat(editedResultId).startsWith("agent3-pm-");
        assertThat(runAfterVat.reviewBundle().resultIds().get("agent3")).isEqualTo(editedResultId);
        var savedA3 = mapper.readTree(resultRepository.findByRunIdAndResultId(runId, editedResultId).orElseThrow().getResultPayload());
        assertThat(savedA3.path("documents").path("agreement").path("body").asText()).contains("초기 제안 문안");
        assertThat(savedA3.path("plan_detail").path("plan").path("impact_business_days").asInt()).isEqualTo(2);

        // 변경된 부가세 스냅샷으로도 최종 승인 및 협의안 생성이 최신 해시와 일치하게 통과해야 한다.
        coordinationService.finalReviewDecision(actorId, runId,
                new FinalReviewDecisionRequest(runAfterVat.state().stateRevision(), "v-app", runAfterVat.reviewBundle(), "PM", "approve"));
        ProposalVersion proposal = proposalRepository.findByReviewVersionIdOrderByProposalVersionNoDesc(reviewVersionId).get(0);
        assertThat(proposal.getProposedAmount()).isEqualByComparingTo("3181818");
        assertThat(proposal.getCalculationSnapshotHash()).isEqualTo(updated.pricing().path("input_hash").asText());
    }
}
