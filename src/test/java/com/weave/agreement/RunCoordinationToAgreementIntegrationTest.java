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
import com.weave.agreement.entity.ChangeAgreement;
import com.weave.agreement.entity.DeliveryRecord;
import com.weave.agreement.entity.ProposalVersion;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.agreement.repository.AgreementItemRepository;
import com.weave.agreement.repository.ChangeAgreementRepository;
import com.weave.agreement.repository.DeliveryRecordRepository;
import com.weave.agreement.repository.ProposalVersionRepository;
import com.weave.agreement.service.AgreementService;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.facade.CommonFacade;
import com.weave.estimate.entity.EstimateLine;
import com.weave.estimate.entity.InternalApproval;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.estimate.repository.EstimateLineRepository;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.estimate.service.EstimateService;
import com.weave.project.dto.AgreementBaselineCommand;
import com.weave.project.dto.JobRoleResponse;
import com.weave.project.dto.ProjectMembershipContext;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.facade.ProjectFacade;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunCoordinationDtos.*;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunStatus;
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
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/**
 * [과제 2 E2E 검증]
 * Run 오케스트레이션(Agent 1~3 완료) -> D 내부 승인 -> E 협의안 자동 발급 -> 전달 -> 고객 승인 -> A 신규 기준선 갱신까지
 * 전체 파이프라인의 실제 DB(PostgreSQL) 연동 완주를 검증한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({
        RunStateService.class, RunCoordinationService.class,
        EstimateService.class, EstimateFacade.class,
        AgreementService.class, AgreementFacade.class,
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
    private EstimateLineRepository estimateLineRepository;
    @Autowired
    private InternalApprovalRepository internalApprovalRepository;
    @Autowired
    private ProposalVersionRepository proposalRepository;
    @Autowired
    private DeliveryRecordRepository deliveryRepository;
    @Autowired
    private ChangeAgreementRepository agreementRepository;
    @Autowired
    private AgreementItemRepository agreementItemRepository;
    @Autowired
    private AgreementService agreementService;
    @Autowired
    private AgreementFacade agreementFacade;

    @MockitoBean
    private CommonFacade commonFacade;
    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;
    @MockitoBean
    private ProjectFacade projectFacade;
    @MockitoBean
    private AiAnalysisFacade aiAnalysisFacade;
    @MockitoBean
    private ScopeFacade scopeFacade;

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

        given(projectFacade.findMembershipContext(projectId))
                .willReturn(Optional.of(new ProjectMembershipContext(projectId, companyId)));

        given(scopeFacade.getConfirmedJudgments(reviewVersionId))
                .willReturn(List.of(new ConfirmedJudgmentView(requestItemId, stableItemKey, UUID.randomUUID(),
                        ScopeStatus.OUT_OF_SCOPE, "과업 범위 외 판단", null, OffsetDateTime.now())));

        UUID jobRoleId = UUID.randomUUID();
        UUID roleRateId = UUID.randomUUID();
        given(projectFacade.getJobRolesByProject(projectId))
                .willReturn(List.of(new JobRoleResponse(jobRoleId, JobRoleCode.BE, "BE")));

        // 단가표 Stubbing (BE = 700,000 KRW/MD, 원가 500,000 KRW/MD)
        RateCardResponse rateCard = new RateCardResponse(
                rateCardId, 1, LocalDate.of(2026, 1, 1), BigDecimal.valueOf(8), "KRW",
                List.of(new RoleRateResponse(
                        roleRateId, jobRoleId, JobRoleCode.BE, "BE",
                        BigDecimal.valueOf(500000), BigDecimal.valueOf(700000)
                )),
                OffsetDateTime.now(), actorId
        );
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(rateCard));
    }

    @Test
    @DisplayName("전체 파이프라인 E2E 완주: Run 실행 -> 산정 및 초안 작성 -> PM 승인 -> E 협의안 자동생성 -> 전달 동결 -> 고객 승인 -> 기준선 갱신")
    void completeEndToEndPipeline() throws Exception {
        // -------------------------------------------------------------
        // Step 1: Run 생성 (고정 ID 대신 실제 동적 UUID로 생성)
        // -------------------------------------------------------------
        CreateRunRequest createRunReq = new CreateRunRequest(projectId, changeRequestId);
        RunStateView runView = runStateService.create(actorId, createRunReq);
        UUID runId = runView.runId();
        assertThat(runId).isNotNull();
        assertThat(runView.status()).isEqualTo(RunStatus.QUEUED);

        // -------------------------------------------------------------
        // Step 2: Agent 1 & Agent 2 순차 실행 및 결과 커밋
        // -------------------------------------------------------------
        // Agent 1 Lease & Commit
        ExecutionReceiptView leaseA1 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT1, 0L, "op-acq-a1", 600, false));
        ObjectNode a1Payload = mapper.createObjectNode();
        a1Payload.put("status", "SUCCESS");
        ArrayNode items = a1Payload.putArray("items");
        items.addObject().put("item_id", requestItemId.toString()).put("title", "결제 연동");
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT1, 1L, "op-com-a1", "a1-res", leaseA1.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of(), a1Payload, RunStatus.RUNNING));

        // Agent 2 Lease & Commit
        ExecutionReceiptView leaseA2 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT2, 2L, "op-acq-a2", 600, false));
        ObjectNode a2Payload = mapper.createObjectNode();
        a2Payload.put("status", "OUT_OF_SCOPE");
        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT2, 3L, "op-com-a2", "a2-res", leaseA2.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res"), a2Payload, RunStatus.RUNNING));

        // -------------------------------------------------------------
        // Step 3: Agent 3 산정 내역(5.0 MD = 3,500,000 KRW) 및 협의안 문서 초안 커밋
        // -------------------------------------------------------------
        ExecutionReceiptView leaseA3 = coordinationService.acquireExecution(
                actorId, runId, new AcquireExecutionRequest(AgentType.AGENT3, 4L, "op-acq-a3", 600, false));

        ObjectNode a3Payload = mapper.createObjectNode();
        a3Payload.put("status", "IMPACT_DRAFT_READY");
        ArrayNode estimatesNode = a3Payload.putArray("estimates");
        ObjectNode estimateGroup = estimatesNode.addObject();
        estimateGroup.put("group_id", 1);
        estimateGroup.put("status", "estimable");
        estimateGroup.putArray("item_ids").add(requestItemId.toString());

        ArrayNode linesNode = estimateGroup.putArray("lines");
        ObjectNode line1 = linesNode.addObject();
        line1.put("line_id", 1);
        line1.put("task", "결제 연동 모듈 개발");
        line1.put("role", "BE");
        line1.put("md", 5.0);
        line1.put("cost", 3500000);

        ObjectNode totals = estimateGroup.putObject("totals");
        totals.put("md", 5.0);
        totals.put("price", 3500000);
        totals.put("cost", 2500000);

        // 고객 제안 문서 초안 (documents.agreement.body)
        ObjectNode documents = a3Payload.putObject("documents");
        ObjectNode agreementDoc = documents.putObject("agreement");
        agreementDoc.put("body", "PG 결제 모듈 연동 추가 개발에 관한 최종 고객 협의안입니다.");

        coordinationService.commitExecution(actorId, runId, new FencedCommitRequest(
                AgentType.AGENT3, 5L, "op-com-a3", "a3-res", leaseA3.executionToken(),
                ResultExecutionStatus.COMPLETED, List.of("a1-res", "a2-res"), a3Payload, RunStatus.RUNNING));

        // Agent 3 커밋 후 실제 DB에 estimate_line 영속화 확인
        List<EstimateLine> savedLines = estimateLineRepository.findByRequestItemId(requestItemId);
        assertThat(savedLines).hasSize(1);
        assertThat(savedLines.get(0).getSellingRateSnapshot().multiply(savedLines.get(0).getEstimatedMd()))
                .isEqualByComparingTo(BigDecimal.valueOf(3500000));
        assertThat(savedLines.get(0).getConfirmedAt()).isNull(); // 승인 전에는 null

        // -------------------------------------------------------------
        // Step 4: PM 최종 검토 요청 및 승인(approve)
        // -------------------------------------------------------------
        String docFingerprint = payloadFingerprint(documents);
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "a1-res", "agent2", "a2-res", "agent3", "a3-res"),
                docFingerprint
        );

        // 검토 요청 (revision 6 -> 7)
        coordinationService.requestFinalReview(actorId, runId, new RequestFinalReviewRequest(6L, "op-review", bundle));

        // PM 승인 (revision 7 -> 8)
        coordinationService.finalReviewDecision(actorId, runId, new FinalReviewDecisionRequest(7L, "op-approve", bundle, "PM", "approve"));

        // -------------------------------------------------------------
        // [검증 1] 승인 결과: DB에 proposal_version과 internal_approval이 자동 생성되고 estimate_line 확정
        // -------------------------------------------------------------
        List<ProposalVersion> proposals = proposalRepository.findByReviewVersionIdOrderByProposalVersionNoDesc(reviewVersionId);
        assertThat(proposals).hasSize(1);
        ProposalVersion generatedProposal = proposals.get(0);
        assertThat(generatedProposal.getProposalText()).isEqualTo("PG 결제 모듈 연동 추가 개발에 관한 최종 고객 협의안입니다.");
        assertThat(generatedProposal.getProposedAmount()).isEqualByComparingTo(BigDecimal.valueOf(3500000));
        assertThat(generatedProposal.getFrozenAt()).isNull(); // 아직 전달 전 초안 상태

        List<InternalApproval> approvals = internalApprovalRepository.findByProposalVersionIdIn(List.of(generatedProposal.getProposalVersionId()));
        assertThat(approvals).hasSize(1);
        InternalApproval generatedApproval = approvals.get(0);
        assertThat(generatedApproval.getInternalApprovalStatus()).isEqualTo("APPROVED");
        assertThat(generatedApproval.getApprovedContentHash()).isEqualTo(generatedProposal.getProposalContentHash());

        // 견적 라인 confirmedAt 설정 확인
        List<EstimateLine> confirmedLines = estimateLineRepository.findByRequestItemId(requestItemId);
        assertThat(confirmedLines.get(0).getConfirmedAt()).isNotNull();

        // -------------------------------------------------------------
        // Step 5: E파트 고객 전달 (POST /api/v1/agreements/proposals/{id}/deliveries)
        // -------------------------------------------------------------
        DeliveryCreateRequest deliveryReq = new DeliveryCreateRequest(
                generatedApproval.getInternalApprovalId(),
                "client_lead@company.com",
                DeliveryChannel.EMAIL,
                OffsetDateTime.parse("2026-11-13T10:15:00Z"),
                "결제 연동 견적 및 협의안 발송 완료"
        );

        DeliveryResponse delivery = agreementService.recordDelivery(
                generatedProposal.getProposalVersionId(), deliveryReq, actorId);

        assertThat(delivery.deliveryRecordId()).isNotNull();

        // DB 확인: 전달 기록 저장 및 제안서 동결
        DeliveryRecord deliveryRecord = deliveryRepository.findById(delivery.deliveryRecordId()).orElseThrow();
        assertThat(deliveryRecord.getDeliveryRecipient()).isEqualTo("client_lead@company.com");
        ProposalVersion frozenProposal = proposalRepository.findById(generatedProposal.getProposalVersionId()).orElseThrow();
        assertThat(frozenProposal.getFrozenAt()).isNotNull();

        // -------------------------------------------------------------
        // Step 6: 고객 승인 및 최종 합의 원자적 확정 (POST /api/v1/agreements/deliveries/{id}/responses)
        // -------------------------------------------------------------
        UUID signedDocumentVersionId = UUID.randomUUID();
        UUID evidenceFileId = UUID.randomUUID();

        FinalAgreementInput finalAgreementInput = new FinalAgreementInput(
                projectId, signedDocumentVersionId, baselineId, CommercialDecision.PAID,
                BigDecimal.valueOf(3500000), "KRW", true, true,
                List.of(new AgreementItemInput(
                        requestItemId, "PG 결제 연동 전체 과업 범위 합의", BigDecimal.valueOf(3500000), ChargeType.PAID
                ))
        );

        CustomerResponseCreateRequest responseReq = new CustomerResponseCreateRequest(
                CustomerResponseStatus.APPROVED,
                "고객사 결제 연동 추가안 350만원으로 최종 승인합니다.",
                "이순신",
                "고객사 프로젝트 총괄",
                OffsetDateTime.parse("2026-11-13T10:30:00Z"),
                List.of(evidenceFileId),
                finalAgreementInput
        );

        CustomerResponseView responseView = agreementService.recordResponse(
                delivery.deliveryRecordId(), responseReq, actorId);

        // -------------------------------------------------------------
        // [검증 2] 고객 합의 및 항목 영속화, A파트 신규 기준선(Baseline) 발행 검증
        // -------------------------------------------------------------
        assertThat(responseView.status()).isEqualTo(CustomerResponseStatus.APPROVED);
        assertThat(responseView.finalAgreement()).isNotNull();
        UUID changeAgreementId = responseView.finalAgreement().changeAgreementId();

        // DB에서 최종 합의 확인
        ChangeAgreement agreement = agreementRepository.findById(changeAgreementId).orElseThrow();
        assertThat(agreement.getAgreedAmount()).isEqualByComparingTo(BigDecimal.valueOf(3500000));
        assertThat(agreement.getAgreementCommercialDecision()).isEqualTo(CommercialDecision.PAID);

        // 항목 및 stableItemKey 영속화 확인
        var itemsList = agreementItemRepository.findByChangeAgreementChangeAgreementId(changeAgreementId);
        assertThat(itemsList).hasSize(1);
        assertThat(itemsList.get(0).getStableItemKey()).isEqualTo(stableItemKey);
        assertThat(itemsList.get(0).getAgreedAmount()).isEqualByComparingTo(BigDecimal.valueOf(3500000));

        // A-18 신규 기준선 생성 커맨드 호출 검증
        ArgumentCaptor<AgreementBaselineCommand> baselineCaptor = ArgumentCaptor.forClass(AgreementBaselineCommand.class);
        verify(projectFacade).createBaselineFromAgreement(baselineCaptor.capture());
        AgreementBaselineCommand baselineCommand = baselineCaptor.getValue();
        assertThat(baselineCommand.projectId()).isEqualTo(projectId);
        assertThat(baselineCommand.changeAgreementId()).isEqualTo(changeAgreementId);
        assertThat(baselineCommand.agreementDocumentVersionId()).isEqualTo(signedDocumentVersionId);

        // -------------------------------------------------------------
        // Step 7: Facade 조회 및 이력 타임라인 검증 (A/C/F 타 파트 연계 검증)
        // -------------------------------------------------------------
        // 1. Facade 전체 합의 조회
        AgreementView view = agreementFacade.getAgreement(changeAgreementId);
        assertThat(view.agreedAmount()).isEqualByComparingTo(BigDecimal.valueOf(3500000));
        assertThat(view.items()).hasSize(1);

        // 2. Facade C파트 approved_change_ref 검증 통과 확인
        agreementFacade.validateApprovedChangeReference(changeAgreementId, projectId, stableItemKey);

        // 3. E-07 타임라인 이력 조회 (전달 -> 고객 승인 이벤트 순서)
        List<HistoryEvent> history = agreementService.getHistory(reviewVersionId, actorId);
        assertThat(history).hasSize(2);
        assertThat(history.get(0).type()).isEqualTo("DELIVERY");
        assertThat(history.get(0).status()).isEqualTo("DELIVERED");
        assertThat(history.get(1).type()).isEqualTo("CUSTOMER_RESPONSE");
        assertThat(history.get(1).status()).isEqualTo("APPROVED");
    }

    private String payloadFingerprint(Object payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(mapper.writeValueAsBytes(payload));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
