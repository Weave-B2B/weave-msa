package com.weave.estimate.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.estimate.dto.EstimateDtos.*;
import com.weave.estimate.entity.EstimateLine;
import com.weave.estimate.entity.InternalApproval;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.repository.EstimateLineRepository;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.global.exception.BusinessException;
import com.weave.estimate.integration.EstimateProjectGateway.JobRoleView;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import com.weave.estimate.integration.EstimateProjectGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EstimateServiceTest {

    @Mock
    private EstimateLineRepository estimateLineRepository;
    @Mock
    private InternalApprovalRepository internalApprovalRepository;
    @Mock
    private EstimateProjectGateway projectFacade;
    @Mock
    private ChangeRequestFacade changeRequestFacade;
    @Mock
    private EstimateAuthorizationGateway commonFacade;
    @Mock
    private org.springframework.beans.factory.ObjectProvider<com.weave.agreement.facade.AgreementFacade> agreementFacadeProvider;
    @Mock
    private com.weave.agreement.facade.AgreementFacade agreementFacade;
    @Mock
    private Clock clock;

    @InjectMocks
    private EstimateService estimateService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OffsetDateTime fixedNow = OffsetDateTime.parse("2026-11-12T10:00:00Z");

    private UUID projectId;
    private UUID reviewVersionId;
    private UUID actorMemberId;
    private UUID requestItemId;
    private UUID jobRoleBeId;
    private UUID jobRoleFeId;
    private UUID roleRateBeId;
    private UUID roleRateFeId;
    private RateCardSnapshot testRateCard;
    private List<JobRoleView> testJobRoles;

    @BeforeEach
    void setUp() {
        projectId = UUID.randomUUID();
        reviewVersionId = UUID.randomUUID();
        actorMemberId = UUID.randomUUID();
        requestItemId = UUID.randomUUID();
        jobRoleBeId = UUID.randomUUID();
        jobRoleFeId = UUID.randomUUID();
        roleRateBeId = UUID.randomUUID();
        roleRateFeId = UUID.randomUUID();

        RoleRate beRate = new RoleRate(
                roleRateBeId, jobRoleBeId, "BE", "백엔드 개발자",
                BigDecimal.valueOf(400000), BigDecimal.valueOf(600000)
        );
        RoleRate feRate = new RoleRate(
                roleRateFeId, jobRoleFeId, "FE", "프론트엔드 개발자",
                BigDecimal.valueOf(350000), BigDecimal.valueOf(550000)
        );

        testRateCard = new RateCardSnapshot(
                UUID.randomUUID(), BigDecimal.valueOf(8), List.of(beRate, feRate)
        );

        testJobRoles = List.of(
                new JobRoleView(jobRoleBeId, "BE", "백엔드 개발자"),
                new JobRoleView(jobRoleFeId, "FE", "프론트엔드 개발자")
        );

        given(clock.instant()).willReturn(fixedNow.toInstant());
        given(clock.getZone()).willReturn(ZoneOffset.UTC);
        given(agreementFacadeProvider.getIfAvailable()).willReturn(agreementFacade);
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(testRateCard));
        given(projectFacade.findRateCardByRoleRateId(roleRateBeId)).willReturn(Optional.of(testRateCard));
    }

    @Test
    void historicalForeignCurrencyIsReadableWithoutFalseRecalculation() {
        var review = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(review);
        var item = new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "기능", "function", null, null, null, "CUSTOMER");
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(), List.of(), List.of(item)));
        var line = EstimateLine.create(requestItemId, roleRateBeId, jobRoleBeId, "task", BigDecimal.ONE,
                BigDecimal.TEN, BigDecimal.valueOf(20), null, "DRAFT", actorMemberId, fixedNow);
        given(estimateLineRepository.findByRequestItemIdIn(List.of(requestItemId))).willReturn(List.of(line));
        given(projectFacade.getJobRolesByProject(projectId)).willReturn(testJobRoles);
        given(projectFacade.findRateCardByRoleRateId(roleRateBeId)).willReturn(Optional.of(
                new RateCardSnapshot(testRateCard.rateCardVersionId(), BigDecimal.valueOf(8), testRateCard.roleRates(), "USD")));
        var summary = estimateService.getEstimateSummary(reviewVersionId, actorMemberId);
        assertThat(summary.currency()).isEqualTo("USD");
        assertThat(summary.lines()).hasSize(1);
        assertThat(summary.pricing()).isNull();
        assertThat(summary.calculationUnavailableReason()).contains("KRW");
    }

    @Test
    @DisplayName("syncEstimateLinesFromAgent3: Agent 3 산정 결과를 받아 estimate_line에 정상 동기화한다")
    void syncEstimateLinesFromAgent3_success() {
        ReviewContext reviewContext = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(reviewContext);
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(testRateCard));

        ReviewItemsResponse.Item item = new ReviewItemsResponse.Item(
                requestItemId, UUID.randomUUID(), "리뷰 기능", "function", null, null, null, "CUSTOMER"
        );
        ReviewItemsResponse itemsResponse = new ReviewItemsResponse(
                reviewVersionId, reviewContext.changeRequestId(), projectId, reviewContext.baselineId(),
                List.of(), List.of(item)
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(itemsResponse);
        given(projectFacade.getJobRolesByProject(projectId)).willReturn(testJobRoles);

        // Mock Agent 3 Output JSON
        ObjectNode agent3Output = objectMapper.createObjectNode();
        ArrayNode estimates = agent3Output.putArray("estimates");
        ObjectNode est = estimates.addObject();
        est.putArray("item_ids").add(requestItemId.toString());
        ArrayNode lines = est.putArray("lines");

        ObjectNode line1 = lines.addObject();
        line1.put("task", "리뷰 API 개발");
        line1.put("role", "BE");
        line1.put("md", 3.5);
        line1.put("assumption", "기존 DB 재사용");

        ObjectNode line2 = lines.addObject();
        line2.put("task", "리뷰 UI 화면 구현");
        line2.put("role", "FE");
        line2.put("md", 2.0);

        EstimateLine savedLine1 = EstimateLine.create(
                requestItemId, roleRateBeId, jobRoleBeId, "리뷰 API 개발",
                BigDecimal.valueOf(3.5), BigDecimal.valueOf(400000), BigDecimal.valueOf(600000),
                "기존 DB 재사용", "DRAFT", actorMemberId, fixedNow
        );
        EstimateLine savedLine2 = EstimateLine.create(
                requestItemId, roleRateFeId, jobRoleFeId, "리뷰 UI 화면 구현",
                BigDecimal.valueOf(2.0), BigDecimal.valueOf(350000), BigDecimal.valueOf(550000),
                null, "DRAFT", actorMemberId, fixedNow
        );

        given(estimateLineRepository.saveAll(anyCollection())).willReturn(List.of(savedLine1, savedLine2));

        List<EstimateLineResponse> responses = estimateService.syncEstimateLinesFromAgent3(
                reviewVersionId, agent3Output, actorMemberId
        );

        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).task()).isEqualTo("리뷰 API 개발");
        assertThat(responses.get(0).jobRoleCode()).isEqualTo("BE");
        assertThat(responses.get(0).estimatedMd()).isEqualByComparingTo(BigDecimal.valueOf(3.5));
        assertThat(responses.get(0).internalAmount()).isEqualByComparingTo(BigDecimal.valueOf(1400000)); // 3.5 * 400,000
        assertThat(responses.get(0).sellingAmount()).isEqualByComparingTo(BigDecimal.valueOf(2100000));  // 3.5 * 600,000

        verify(estimateLineRepository).deleteByRequestItemIdInAndEstimateStatus(List.of(requestItemId), "DRAFT");
        verify(estimateLineRepository).saveAll(anyCollection());
    }

    @Test
    @DisplayName("syncEstimateLinesFromAgent3: 공수(MD)가 0.5 단위가 아니면 INVALID_EFFORT_MD 예외를 던진다")
    void syncEstimateLinesFromAgent3_invalidMd() {
        ReviewContext reviewContext = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(reviewContext);
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(testRateCard));

        ReviewItemsResponse.Item item = new ReviewItemsResponse.Item(
                requestItemId, UUID.randomUUID(), "리뷰 기능", "function", null, null, null, "CUSTOMER"
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(),
                List.of(), List.of(item)
        ));

        ObjectNode agent3Output = objectMapper.createObjectNode();
        ArrayNode estimates = agent3Output.putArray("estimates");
        ObjectNode est = estimates.addObject();
        ArrayNode lines = est.putArray("lines");
        ObjectNode line1 = lines.addObject();
        line1.put("task", "리뷰 API 개발");
        line1.put("role", "BE");
        line1.put("md", 3.3); // 0.5 단위 아님!

        assertThatThrownBy(() -> estimateService.syncEstimateLinesFromAgent3(reviewVersionId, agent3Output, actorMemberId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.INVALID_EFFORT_MD));

        verify(estimateLineRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("getEstimateSummary: 산정 라인들의 총 공수, 직군별 공수, 원가, 판매가, 마진을 정확히 집계한다")
    void getEstimateSummary_success() {
        ReviewContext reviewContext = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(reviewContext);

        ReviewItemsResponse.Item item = new ReviewItemsResponse.Item(
                requestItemId, UUID.randomUUID(), "리뷰 기능", "function", null, null, null, "CUSTOMER"
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(),
                List.of(), List.of(item)
        ));

        EstimateLine line1 = EstimateLine.create(
                requestItemId, roleRateBeId, jobRoleBeId, "BE 작업",
                BigDecimal.valueOf(3.0), BigDecimal.valueOf(400000), BigDecimal.valueOf(600000),
                null, "DRAFT", actorMemberId, fixedNow
        );
        EstimateLine line2 = EstimateLine.create(
                requestItemId, roleRateFeId, jobRoleFeId, "FE 작업",
                BigDecimal.valueOf(2.0), BigDecimal.valueOf(300000), BigDecimal.valueOf(500000),
                null, "DRAFT", actorMemberId, fixedNow
        );

        given(estimateLineRepository.findByRequestItemIdIn(List.of(requestItemId))).willReturn(List.of(line1, line2));
        given(projectFacade.getJobRolesByProject(projectId)).willReturn(testJobRoles);
        given(projectFacade.findRateCardByRoleRateId(roleRateFeId)).willReturn(Optional.of(testRateCard));

        EstimateSummaryResponse summary = estimateService.getEstimateSummary(reviewVersionId, actorMemberId);

        // 총 공수: 3.0 + 2.0 = 5.0
        assertThat(summary.totalMd()).isEqualByComparingTo(BigDecimal.valueOf(5.0));
        // 직군별 공수: BE 3.0, FE 2.0
        assertThat(summary.mdByRole().get("BE")).isEqualByComparingTo(BigDecimal.valueOf(3.0));
        assertThat(summary.mdByRole().get("FE")).isEqualByComparingTo(BigDecimal.valueOf(2.0));
        // 원가: 3.0 * 400,000 + 2.0 * 300,000 = 1,200,000 + 600,000 = 1,800,000
        assertThat(summary.totalCost()).isEqualByComparingTo(BigDecimal.valueOf(1800000));
        // 판매가: 3.0 * 600,000 + 2.0 * 500,000 = 1,800,000 + 1,000,000 = 2,800,000
        assertThat(summary.totalPrice()).isEqualByComparingTo(BigDecimal.valueOf(2800000));
        // 마진: (2,800,000 - 1,800,000) / 2,800,000 = 1,000,000 / 2,800,000 = 0.3571
        assertThat(summary.margin()).isEqualByComparingTo(BigDecimal.valueOf(0.3571));
        assertThat(summary.lines()).hasSize(2);
    }

    @Test
    @DisplayName("updateEstimateLine: PM이 작업명, 공수, 직군, 가정을 수정하고 수정 사유를 남긴다")
    void updateEstimateLine_success() {
        UUID estimateLineId = UUID.randomUUID();
        EstimateLine line = EstimateLine.create(
                requestItemId, roleRateBeId, jobRoleBeId, "기존 작업",
                BigDecimal.valueOf(2.0), BigDecimal.valueOf(400000), BigDecimal.valueOf(600000),
                null, "DRAFT", actorMemberId, fixedNow
        );

        given(estimateLineRepository.findById(estimateLineId)).willReturn(Optional.of(line));

        RequestItemContext itemContext = new RequestItemContext(
                requestItemId, UUID.randomUUID(), projectId, reviewVersionId, UUID.randomUUID(), null, UUID.randomUUID(), null
        );
        given(changeRequestFacade.getRequestItemContext(requestItemId)).willReturn(itemContext);
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(testRateCard));
        given(projectFacade.getJobRolesByProject(projectId)).willReturn(testJobRoles);

        EstimateLineUpdateRequest updateReq = new EstimateLineUpdateRequest(
                "수정된 BE 고도화 작업",
                jobRoleBeId,
                roleRateBeId,
                BigDecimal.valueOf(4.5),
                "신규 보안 요구사항 반영",
                "PM 요구사항 구체화로 2.5MD 증액"
        );

        EstimateLineResponse response = estimateService.updateEstimateLine(estimateLineId, updateReq, actorMemberId);

        assertThat(response.task()).isEqualTo("수정된 BE 고도화 작업");
        assertThat(response.estimatedMd()).isEqualByComparingTo(BigDecimal.valueOf(4.5));
        assertThat(response.assumptions()).isEqualTo("신규 보안 요구사항 반영");
        assertThat(response.estimateEditReason()).isEqualTo("PM 요구사항 구체화로 2.5MD 증액");
        assertThat(response.internalAmount()).isEqualByComparingTo(BigDecimal.valueOf(1800000)); // 4.5 * 400,000
        assertThat(response.sellingAmount()).isEqualByComparingTo(BigDecimal.valueOf(2700000));  // 4.5 * 600,000
    }

    @Test
    @DisplayName("updateEstimateLine: 이미 CONFIRMED된 라인은 수정할 수 없으며 LINE_ALREADY_CONFIRMED 예외를 던진다")
    void updateEstimateLine_alreadyConfirmed() {
        UUID estimateLineId = UUID.randomUUID();
        EstimateLine line = EstimateLine.create(
                requestItemId, roleRateBeId, jobRoleBeId, "확정된 작업",
                BigDecimal.valueOf(2.0), BigDecimal.valueOf(400000), BigDecimal.valueOf(600000),
                null, "DRAFT", actorMemberId, fixedNow
        );
        line.confirm(actorMemberId, fixedNow);

        given(estimateLineRepository.findById(estimateLineId)).willReturn(Optional.of(line));
        given(changeRequestFacade.getRequestItemContext(requestItemId)).willReturn(new RequestItemContext(
                requestItemId, UUID.randomUUID(), projectId, reviewVersionId, UUID.randomUUID(), null, UUID.randomUUID(), null
        ));

        EstimateLineUpdateRequest updateReq = new EstimateLineUpdateRequest(
                "수정 시도", jobRoleBeId, roleRateBeId, BigDecimal.valueOf(3.0), null, "사유"
        );

        assertThatThrownBy(() -> estimateService.updateEstimateLine(estimateLineId, updateReq, actorMemberId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.LINE_ALREADY_CONFIRMED));
    }

    @Test
    @DisplayName("createInternalApproval: PM 최종 승인 시 결재 레코드를 APPROVED 상태로 저장한다")
    void createInternalApproval_success() {
        UUID proposalVersionId = UUID.randomUUID();
        UUID pmId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();
        String hash = "1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef";

        given(internalApprovalRepository.existsByProposalVersionId(proposalVersionId)).willReturn(false);

        ArgumentCaptor<InternalApproval> captor = ArgumentCaptor.forClass(InternalApproval.class);
        given(internalApprovalRepository.save(captor.capture())).willAnswer(invocation -> invocation.getArgument(0));

        InternalApprovalResponse response = estimateService.createInternalApproval(
                proposalVersionId, pmId, requesterId, "최종 영향 산정 승인", hash
        );

        assertThat(response.proposalVersionId()).isEqualTo(proposalVersionId);
        assertThat(response.internalApprovalStatus()).isEqualTo("APPROVED");
        assertThat(response.approvalReason()).isEqualTo("최종 영향 산정 승인");
        assertThat(response.approvedContentHash()).isEqualTo(hash);
        assertThat(response.requestedAt()).isEqualTo(fixedNow);
        assertThat(response.approvalDecidedAt()).isEqualTo(fixedNow);

        InternalApproval saved = captor.getValue();
        assertThat(saved.getProposalVersionId()).isEqualTo(proposalVersionId);
        assertThat(saved.getInternalApprovalStatus()).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("createInternalApproval: 이미 내부 결재가 존재하면 INTERNAL_APPROVAL_ALREADY_EXISTS 예외를 던진다")
    void createInternalApproval_alreadyExists() {
        UUID proposalVersionId = UUID.randomUUID();
        given(internalApprovalRepository.existsByProposalVersionId(proposalVersionId)).willReturn(true);

        assertThatThrownBy(() -> estimateService.createInternalApproval(
                proposalVersionId, UUID.randomUUID(), UUID.randomUUID(), "승인", "hash"
        )).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.INTERNAL_APPROVAL_ALREADY_EXISTS));

        verify(internalApprovalRepository, never()).save(any());
    }

    @Test
    @DisplayName("confirmEstimateLines: PM 최종 승인 시 해당 검토 버전의 모든 라인을 CONFIRMED 상태로 변경한다")
    void confirmEstimateLines_confirmsAllLines() {
        ReviewItemsResponse itemsResponse = new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(), List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "항목 1", "CHANGE", null, null, null, "CUSTOMER"))
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(itemsResponse);

        EstimateLine line = EstimateLine.create(
                requestItemId, roleRateBeId, jobRoleBeId, "작업 1", BigDecimal.valueOf(1.0),
                BigDecimal.valueOf(400000), BigDecimal.valueOf(600000), null, "DRAFT", actorMemberId, fixedNow
        );
        given(estimateLineRepository.findByRequestItemIdIn(List.of(requestItemId))).willReturn(List.of(line));

        estimateService.confirmEstimateLines(reviewVersionId, actorMemberId);

        assertThat(line.getEstimateStatus()).isEqualTo("CONFIRMED");
        assertThat(line.getConfirmedBy()).isEqualTo(actorMemberId);
        verify(estimateLineRepository).saveAll(List.of(line));
    }

    @Test
    @DisplayName("syncEstimateLinesFromAgent3: PM이 수정한 라인이 존재하면 LINE_ALREADY_EDITED_BY_PM 예외를 던져 덮어쓰기를 방지한다")
    void syncEstimateLines_whenPmEditedLineExists_throwsConflict() {
        ReviewContext reviewContext = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(reviewContext);

        ReviewItemsResponse itemsResponse = new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(), List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "항목 1", "CHANGE", null, null, null, "CUSTOMER"))
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(itemsResponse);

        EstimateLine pmEditedLine = EstimateLine.create(
                requestItemId, roleRateBeId, jobRoleBeId, "PM 수정 작업", BigDecimal.valueOf(2.0),
                BigDecimal.valueOf(400000), BigDecimal.valueOf(600000), null, "DRAFT", actorMemberId, fixedNow
        );
        pmEditedLine.update("PM 수정 작업", jobRoleBeId, roleRateBeId, BigDecimal.valueOf(2.5),
                BigDecimal.valueOf(400000), BigDecimal.valueOf(600000), "가정 수정", "고객 요구사항 반영");

        given(estimateLineRepository.findByRequestItemIdInAndEstimateStatus(List.of(requestItemId), "DRAFT"))
                .willReturn(List.of(pmEditedLine));

        ObjectNode output = objectMapper.createObjectNode();
        ArrayNode estimates = output.putArray("estimates");
        ObjectNode est = estimates.addObject();
        est.putArray("item_ids").add(requestItemId.toString());
        ArrayNode lines = est.putArray("lines");
        ObjectNode l1 = lines.addObject();
        l1.put("task", "AI 원본 덮어쓰기 시도");
        l1.put("role", "BE");
        l1.put("md", 1.0);

        assertThatThrownBy(() -> estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorMemberId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.LINE_ALREADY_EDITED_BY_PM));
    }

    @Test
    @DisplayName("syncEstimateLinesFromAgent3: 검토 버전에 없는 item_id가 지정되면 INVALID_INPUT 예외를 던진다")
    void syncEstimateLinesFromAgent3_rejectsUnknownItemId() {
        ReviewContext reviewContext = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(reviewContext);
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(testRateCard));

        ReviewItemsResponse itemsResponse = new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(), List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "항목 1", "CHANGE", null, null, null, "CUSTOMER"))
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(itemsResponse);

        ObjectNode output = objectMapper.createObjectNode();
        ArrayNode estimates = output.putArray("estimates");
        ObjectNode est = estimates.addObject();
        ArrayNode lines = est.putArray("lines");
        ObjectNode l1 = lines.addObject();
        l1.put("task", "존재하지 않는 항목 연결 작업");
        l1.put("role", "BE");
        l1.put("md", 1.0);
        l1.putArray("item_ids").add("unknown-non-existent-id");

        assertThatThrownBy(() -> estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorMemberId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT));
    }

    @Test
    @DisplayName("syncEstimateLinesFromAgent3: 다중 item_ids 중 하나라도 존재하지 않는 ID가 섞여있으면 INVALID_INPUT 예외를 던진다")
    void syncEstimateLines_partialInvalidItemIds_failsFast() {
        ReviewContext reviewContext = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(reviewContext);

        ReviewItemsResponse itemsResponse = new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(),
                List.of(),
                List.of(new ReviewItemsResponse.Item(requestItemId, UUID.randomUUID(), "항목 1", "CHANGE", null, null, null, "CUSTOMER"))
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(itemsResponse);

        ObjectNode output = objectMapper.createObjectNode();
        ArrayNode estimates = output.putArray("estimates");
        ObjectNode est = estimates.addObject();
        ArrayNode lines = est.putArray("lines");
        ObjectNode l1 = lines.addObject();
        l1.put("task", "공유 작업 부분 유효성 검증");
        l1.put("role", "BE");
        l1.put("md", 1.0);
        l1.putArray("item_ids").add(requestItemId.toString()).add("invalid-second-id");

        assertThatThrownBy(() -> estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorMemberId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT));
    }

    @Test
    @DisplayName("syncEstimateLinesFromAgent3: shared_work_key가 전달되면 엔티티 및 응답에 정상 보존된다")
    void syncEstimateLines_preservesSharedWorkKey() {
        ReviewContext reviewContext = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(reviewContext);

        ReviewItemsResponse.Item item = new ReviewItemsResponse.Item(
                requestItemId, UUID.randomUUID(), "항목 1", "CHANGE", null, null, null, "CUSTOMER"
        );
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(),
                List.of(), List.of(item)
        ));
        given(projectFacade.getJobRolesByProject(projectId)).willReturn(testJobRoles);

        ObjectNode output = objectMapper.createObjectNode();
        ArrayNode estimates = output.putArray("estimates");
        ObjectNode est = estimates.addObject();
        est.putArray("item_ids").add(requestItemId.toString());
        ArrayNode lines = est.putArray("lines");
        ObjectNode l1 = lines.addObject();
        l1.put("task", "공유 작업");
        l1.put("role", "BE");
        l1.put("md", 1.5);
        l1.put("shared_work_key", "SHARED-AUTH-WORK");

        EstimateLine savedLine = EstimateLine.create(
                requestItemId, roleRateBeId, jobRoleBeId, "공유 작업",
                BigDecimal.valueOf(1.5), BigDecimal.valueOf(400000), BigDecimal.valueOf(600000),
                null, "SHARED-AUTH-WORK", "DRAFT", actorMemberId, fixedNow
        );
        given(estimateLineRepository.saveAll(anyCollection())).willReturn(List.of(savedLine));

        List<EstimateLineResponse> result = estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorMemberId);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).sharedWorkKey()).isEqualTo("SHARED-AUTH-WORK");
    }

    @Test
    @DisplayName("getInternalApproval: 요청자 ID가 전달되면 AgreementFacade를 통해 프로젝트 접근 권한을 확인한다")
    void getInternalApproval_assertsProjectAccess() {
        UUID proposalVersionId = UUID.randomUUID();
        InternalApproval approval = InternalApproval.createApproved(
                proposalVersionId, actorMemberId, actorMemberId, "승인", "hash", fixedNow
        );
        given(internalApprovalRepository.findByProposalVersionId(proposalVersionId)).willReturn(Optional.of(approval));

        InternalApprovalResponse response = estimateService.getInternalApproval(proposalVersionId, actorMemberId);

        assertThat(response.proposalVersionId()).isEqualTo(proposalVersionId);
        verify(agreementFacade).getProposal(proposalVersionId, actorMemberId);
    }

    @Test
    @DisplayName("syncEstimateLinesFromAgent3: 존재하지 않는 문자열 rate_card_id가 주어지면 현재 단가표로 임의 대체하지 않고 RATE_CARD_NOT_FOUND 예외를 던진다")
    void syncEstimateLines_rateCardNotFound_failsFast() {
        ReviewContext reviewContext = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(reviewContext);

        ObjectNode output = objectMapper.createObjectNode();
        output.put("rate_card_id", "RC-UNKNOWN-9999");
        output.putArray("estimates").addObject();

        assertThatThrownBy(() -> estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorMemberId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(EstimateErrorCode.RATE_CARD_NOT_FOUND));
    }

    @Test
    void syntheticSuffixMustNotMatchAnUnrelatedProjectVersion() {
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(
                new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false));
        ObjectNode output = objectMapper.createObjectNode();
        output.put("rate_card_id", "RC-SYNTH-2026H2-v1");
        output.putArray("estimates").addObject();
        assertThatThrownBy(() -> estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorMemberId))
                .isInstanceOf(BusinessException.class);
        org.mockito.Mockito.verifyNoInteractions(projectFacade);
        verify(estimateLineRepository, never()).deleteByRequestItemIdInAndEstimateStatus(any(), any());
    }

    private ObjectNode snapshotInput(List<UUID> ids, double md) {
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(
                new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false));
        var items = ids.stream().map(id -> new ReviewItemsResponse.Item(id, UUID.randomUUID(), "항목", "function",
                null, null, null, "CUSTOMER")).toList();
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), projectId, UUID.randomUUID(), List.of(), items));
        given(projectFacade.getJobRolesByProject(projectId)).willReturn(testJobRoles);
        given(projectFacade.findRateCardById(projectId, testRateCard.rateCardVersionId())).willReturn(Optional.of(testRateCard));
        ObjectNode output = objectMapper.createObjectNode();
        output.putObject("source").put("rate_card_id", testRateCard.rateCardVersionId().toString());
        ObjectNode est = output.putArray("estimates").addObject();
        est.put("status", "draft");
        est.put("rate_card_id", testRateCard.rateCardVersionId().toString());
        ObjectNode line = est.putArray("lines").addObject();
        line.put("task", "작업"); line.put("role", "BE"); line.put("md", md);
        line.put("assumption", "조건"); line.put("shared_work_key", "shared-auth");
        for (UUID id : ids) line.withArray("item_ids").add(id.toString());
        est.putObject("totals").put("price", (long)(600000 * md)).put("cost", (long)(400000 * md));
        return output;
    }

    private EstimateLine snapshotLine(double md) {
        return EstimateLine.create(requestItemId, roleRateBeId, jobRoleBeId, "작업", BigDecimal.valueOf(md),
                BigDecimal.valueOf(400000), BigDecimal.valueOf(600000), "조건", "shared-auth", "DRAFT", actorMemberId, fixedNow);
    }

    @Test
    void fullSharedItemIdsAreStoredAndReturnedStructurally() {
        UUID second = UUID.randomUUID();
        ObjectNode output = snapshotInput(List.of(requestItemId, second), 2);
        given(estimateLineRepository.saveAll(anyCollection())).willAnswer(i -> i.getArgument(0));
        var lines = estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorMemberId);
        assertThat(lines.get(0).itemIds()).containsExactlyInAnyOrder(requestItemId, second);
        assertThat(lines.get(0).assumptions()).isEqualTo("조건");
        assertThat(lines.get(0).sharedWorkKey()).isEqualTo("shared-auth");
    }

    @Test
    void stalePmEditedMdCannotBeReviewed() {
        ObjectNode output = snapshotInput(List.of(requestItemId), 2);
        given(estimateLineRepository.findByRequestItemIdIn(anyCollection())).willReturn(List.of(snapshotLine(3)));
        assertThatThrownBy(() -> estimateService.assertMatchesAgent3(reviewVersionId, output, actorMemberId))
                .isInstanceOf(BusinessException.class).hasMessageContaining("갱신");
    }

    @Test
    void sameTotalButChangedAssumptionCannotBeReviewed() {
        ObjectNode output = snapshotInput(List.of(requestItemId), 2);
        EstimateLine actual = snapshotLine(2);
        actual.update(null, null, null, null, null, null, "추가 조건", "PM 수정");
        given(estimateLineRepository.findByRequestItemIdIn(anyCollection())).willReturn(List.of(actual));
        assertThatThrownBy(() -> estimateService.assertMatchesAgent3(reviewVersionId, output, actorMemberId))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void regeneratedExactPmSnapshotPreservesManualRows() {
        ObjectNode output = snapshotInput(List.of(requestItemId), 3);
        EstimateLine actual = snapshotLine(3);
        actual.update(null, null, null, null, null, null, "조건", "PM 수정");
        given(estimateLineRepository.findByRequestItemIdInAndEstimateStatus(anyCollection(), any())).willReturn(List.of(actual));
        given(estimateLineRepository.findByRequestItemIdIn(anyCollection())).willReturn(List.of(actual));
        estimateService.assertMatchesAgent3(reviewVersionId, output, actorMemberId);
        var rows = estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, actorMemberId);
        assertThat(rows.get(0).estimateEditReason()).isEqualTo("PM 수정");
        verify(estimateLineRepository, never()).deleteByRequestItemIdInAndEstimateStatus(any(), any());
    }

    @Test
    void standaloneNonemptyCandidatePreservesDifferentPmEditedEstimate() {
        ObjectNode output = snapshotInput(List.of(requestItemId), 2);
        EstimateLine actual = snapshotLine(3);
        actual.update(null, null, null, null, null, null, "조건", "PM 수정");
        given(estimateLineRepository.findByRequestItemIdInAndEstimateStatus(anyCollection(), eq("DRAFT")))
                .willReturn(List.of(actual));

        var result = estimateService.syncImpactAnalysisCandidate(reviewVersionId, output, actorMemberId);
        assertThat(result.applicationStatus()).isEqualTo(com.weave.estimate.dto.ImpactAnalysisDtos.EstimateApplicationStatus.PRESERVED_PM_EDIT);
        assertThat(actual.getEstimatedMd()).isEqualByComparingTo("3");
        verify(estimateLineRepository, never()).deleteByRequestItemIdInAndEstimateStatus(any(), any());
        verify(estimateLineRepository, never()).saveAll(any());
    }

    @Test
    void standaloneNonemptyCandidateAppliesCalculatedLinesNormally() {
        ObjectNode output = snapshotInput(List.of(requestItemId), 2);
        given(estimateLineRepository.saveAll(anyCollection())).willAnswer(invocation -> invocation.getArgument(0));
        var result = estimateService.syncImpactAnalysisCandidate(reviewVersionId, output, actorMemberId);
        assertThat(result.applicationStatus()).isEqualTo(com.weave.estimate.dto.ImpactAnalysisDtos.EstimateApplicationStatus.APPLIED);
        assertThat(result.lines()).hasSize(1);
        assertThat(result.lines().get(0).sellingAmount()).isEqualByComparingTo("1200000");
        verify(estimateLineRepository).saveAll(any());
    }
    private UUID approvalSetup(String hash, long proposedAmount) {
        snapshotInput(List.of(requestItemId), 2);
        given(estimateLineRepository.findByRequestItemIdIn(anyCollection())).willReturn(List.of(snapshotLine(2)));
        given(agreementFacadeProvider.getObject()).willReturn(agreementFacade);
        UUID id = UUID.randomUUID();
        given(agreementFacade.getProposalForApproval(id, actorMemberId)).willReturn(new com.weave.agreement.dto.AgreementDtos.ProposalResponse(
                id, reviewVersionId, 1, "고객 문안", BigDecimal.valueOf(proposedAmount), "KRW", hash, null, null, fixedNow, actorMemberId));
        return id;
    }

    @Test
    void reapprovalRejectsAnOutdatedDisplayedHash() {
        UUID id = approvalSetup("b".repeat(64), 1200000);
        assertThatThrownBy(() -> estimateService.approveProposal(id,
                new ApprovalRequest("a".repeat(64), "검토"), actorMemberId)).isInstanceOf(BusinessException.class);
        verify(internalApprovalRepository, never()).save(any());
    }

    @Test
    void reapprovalRequiresApprovalPermission() {
        UUID id = approvalSetup("b".repeat(64), 1200000);
        org.mockito.Mockito.doThrow(new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN))
                .when(commonFacade).assertCanApprove(actorMemberId, projectId);
        assertThatThrownBy(() -> estimateService.approveProposal(id,
                new ApprovalRequest("b".repeat(64), "검토"), actorMemberId)).isInstanceOf(BusinessException.class);
        verify(internalApprovalRepository, never()).save(any());
    }

    @Test
    void changingTheEAmountRequiresNewEstimationRatherThanTextReapproval() {
        UUID id = approvalSetup("b".repeat(64), 9900000);
        assertThatThrownBy(() -> estimateService.approveProposal(id,
                new ApprovalRequest("b".repeat(64), "가격 변경"), actorMemberId)).isInstanceOf(BusinessException.class);
        verify(internalApprovalRepository, never()).save(any());
    }

    @Test
    void aDifferentRoleRateCannotSilentlyOverrideTheFixedRateCard() {
        UUID id = UUID.randomUUID();
        given(estimateLineRepository.findById(id)).willReturn(Optional.of(snapshotLine(2)));
        given(changeRequestFacade.getRequestItemContext(requestItemId)).willReturn(new RequestItemContext(
                requestItemId, UUID.randomUUID(), projectId, reviewVersionId, UUID.randomUUID(), null, UUID.randomUUID(), null));
        assertThatThrownBy(() -> estimateService.updateEstimateLine(id,
                new EstimateLineUpdateRequest("작업", jobRoleBeId, UUID.randomUUID(), BigDecimal.valueOf(2), "조건", "수정"), actorMemberId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException)e).getErrorCode()).isEqualTo(EstimateErrorCode.ROLE_RATE_NOT_FOUND));
    }

    @Test
    @DisplayName("단독 Agent 3도 실제 프로젝트·고정 단가표의 공식 합계 스냅샷을 저장한다")
    void standaloneImpactCapturesOfficialProjectPricing() throws Exception {
        var output = snapshotInput(List.of(requestItemId), 2);
        var snapshots = org.mockito.Mockito.mock(com.weave.estimate.repository.EstimateCalculationSnapshotRepository.class);
        var calculator = new EstimateCalculationService(projectFacade,
                new com.weave.estimate.config.CalcPolicyProperties("CONFIRMED", true, new BigDecimal("0.1"), "HALF_UP", null, null, false), Clock.fixed(fixedNow.toInstant(), ZoneOffset.UTC));
        org.springframework.test.util.ReflectionTestUtils.setField(estimateService, "calculationService", calculator);
        org.springframework.test.util.ReflectionTestUtils.setField(estimateService, "calculationSnapshots", snapshots);
        var saved = new ArrayList<EstimateLine>();
        org.mockito.Mockito.when(estimateLineRepository.saveAll(org.mockito.ArgumentMatchers.<Iterable<EstimateLine>>any()))
                .thenAnswer(invocation -> {
                    invocation.<Iterable<EstimateLine>>getArgument(0).forEach(line -> {
                        org.springframework.test.util.ReflectionTestUtils.setField(line, "estimateLineId", UUID.randomUUID());
                        saved.add(line);
                    });
                    return saved;
                });
        given(estimateLineRepository.findByRequestItemIdIn(anyCollection())).willAnswer(invocation -> saved);
        var result = estimateService.syncImpactAnalysisCandidate(reviewVersionId, output, actorMemberId);
        assertThat(result.applicationStatus()).isEqualTo(com.weave.estimate.dto.ImpactAnalysisDtos.EstimateApplicationStatus.APPLIED);
        var capture = ArgumentCaptor.forClass(com.weave.estimate.entity.EstimateCalculationSnapshot.class);
        verify(snapshots).save(capture.capture());
        var json = objectMapper.readTree(capture.getValue().getPayload());
        assertThat(json.path("snapshot").path("inputs").path("project_id").asText()).isEqualTo(projectId.toString());
        assertThat(json.path("pricing").path("rate_card_id").asText()).isEqualTo(testRateCard.rateCardVersionId().toString());
        assertThat(json.path("pricing").path("supply_amount").asLong()).isEqualTo(1200000);
        assertThat(json.path("pricing").path("direct_cost").asLong()).isEqualTo(800000);
        assertThat(capture.getValue().getInputHash()).isNotBlank();
    }

    @Test
    @DisplayName("확정 견적을 보존한 후보 결과는 공식 계산 스냅샷을 덮어쓰지 않는다")
    void protectedStandaloneCandidateDoesNotCapturePricing() {
        var output = snapshotInput(List.of(requestItemId), 2);
        var snapshots = org.mockito.Mockito.mock(com.weave.estimate.repository.EstimateCalculationSnapshotRepository.class);
        var calculator = org.mockito.Mockito.mock(EstimateCalculationService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(estimateService, "calculationService", calculator);
        org.springframework.test.util.ReflectionTestUtils.setField(estimateService, "calculationSnapshots", snapshots);
        given(estimateLineRepository.existsByRequestItemIdInAndEstimateStatus(anyCollection(), eq("CONFIRMED"))).willReturn(true);
        var result = estimateService.syncImpactAnalysisCandidate(reviewVersionId, output, actorMemberId);
        assertThat(result.applicationStatus()).isEqualTo(com.weave.estimate.dto.ImpactAnalysisDtos.EstimateApplicationStatus.PRESERVED_CONFIRMED);
        org.mockito.Mockito.verifyNoInteractions(snapshots, calculator);
    }

    private com.weave.agreement.dto.AgreementDtos.ProposalResponse reviewProposal(UUID proposalId, boolean complete) {
        return new com.weave.agreement.dto.AgreementDtos.ProposalResponse(proposalId, reviewVersionId, 1, "조건", new BigDecimal("150000"), "KRW", "b".repeat(64),
                com.weave.agreement.domain.ProposalStatus.DRAFT, null, fixedNow, actorMemberId, "a".repeat(64),
                complete ? new com.weave.agreement.dto.AgreementDtos.RegistrationDetails("견적", "고객 담당자", LocalDate.of(2026,12,1), "별도 협의") : null);
    }
    private EstimateService reviewService(UUID proposalId, boolean complete) {
        var service=org.mockito.Mockito.spy(estimateService);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"clock",Clock.fixed(fixedNow.toInstant(),java.time.ZoneId.of("Asia/Seoul")));
        given(agreementFacadeProvider.getObject()).willReturn(agreementFacade);
        given(agreementFacade.getProposalForApproval(proposalId,actorMemberId)).willReturn(reviewProposal(proposalId,complete));
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(new ReviewContext(reviewVersionId,projectId,UUID.randomUUID(),fixedNow,UUID.randomUUID(),1,true));
        var pricing=objectMapper.createObjectNode().put("input_hash","a".repeat(64));
        org.mockito.Mockito.doReturn(new EstimateSummaryResponse(BigDecimal.ONE,Map.of(),BigDecimal.ONE,new BigDecimal("150000"),null,"KRW",List.of(),
                new BigDecimal("150000"),BigDecimal.ZERO,BigDecimal.ZERO,new BigDecimal("150000"),new BigDecimal("15000"),new BigDecimal("165000"),null,null,pricing)).when(service).getEstimateSummary(reviewVersionId,actorMemberId);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"calculationService",org.mockito.Mockito.mock(EstimateCalculationService.class));
        given(internalApprovalRepository.findByProposalVersionIdIn(List.of(proposalId))).willReturn(List.of());
        given(internalApprovalRepository.save(any())).willAnswer(call->call.getArgument(0));
        return service;
    }
    @Test void reviewRequestIsPendingAndNeverConfirmsEstimateLines() {
        UUID proposal=UUID.randomUUID(),reviewer=UUID.randomUUID();var service=reviewService(proposal,true);
        var response=service.requestReview(proposal,new ReviewRequest(reviewer,"b".repeat(64),"금액 확인 요청"),actorMemberId);
        assertThat(response.internalApprovalStatus()).isEqualTo("PENDING");assertThat(response.companyMemberId()).isEqualTo(reviewer);
        assertThat(response.approvalDecidedAt()).isNull();verify(commonFacade).assertCanApprove(reviewer,projectId);
        verify(estimateLineRepository,never()).saveAll(any());
    }
    @Test void reviewRequestRejectsMissingRegistrationDetails() {
        UUID proposal=UUID.randomUUID();var service=reviewService(proposal,false);
        assertThatThrownBy(()->service.requestReview(proposal,new ReviewRequest(UUID.randomUUID(),"b".repeat(64),"확인"),actorMemberId)).isInstanceOf(BusinessException.class).hasMessageContaining("수신자");
        verify(internalApprovalRepository,never()).save(any());
    }
    @Test void reviewRequestRejectsOldDocumentHash() {
        UUID proposal=UUID.randomUUID();var service=reviewService(proposal,true);
        assertThatThrownBy(()->service.requestReview(proposal,new ReviewRequest(UUID.randomUUID(),"c".repeat(64),"확인"),actorMemberId)).isInstanceOf(BusinessException.class);
        verify(internalApprovalRepository,never()).save(any());
    }
    @Test void changedDraftInvalidatesPendingReviewToo() {
        UUID proposal=UUID.randomUUID();var pending=InternalApproval.create(proposal,actorMemberId,actorMemberId,"PENDING","확인","b".repeat(64),fixedNow,null);
        given(internalApprovalRepository.findByProposalVersionIdIn(List.of(proposal))).willReturn(List.of(pending));
        estimateService.invalidateProposalApproval(proposal);assertThat(pending.getInternalApprovalStatus()).isEqualTo("SUPERSEDED");
    }


    @Test
    @DisplayName("목록 카드 산정 요약: 검토 버전별 MD·시간·원가 합계, 단가표는 한 번만 조회하고 확정 여부를 표시한다")
    void briefsSumLinesPerReview() {
        UUID reviewA = UUID.randomUUID(), reviewB = UUID.randomUUID(), reviewEmpty = UUID.randomUUID();
        UUID itemA1 = UUID.randomUUID(), itemA2 = UUID.randomUUID(), itemB = UUID.randomUUID();
        UUID be = UUID.randomUUID(), fe = UUID.randomUUID();
        var card = new EstimateProjectGateway.RateCardSnapshot(UUID.randomUUID(), BigDecimal.valueOf(8), List.of(
                new EstimateProjectGateway.RoleRate(be, UUID.randomUUID(), "BE", "백엔드", BigDecimal.valueOf(250000), BigDecimal.valueOf(400000)),
                new EstimateProjectGateway.RoleRate(fe, UUID.randomUUID(), "FE", "프론트", BigDecimal.valueOf(220000), BigDecimal.valueOf(350000))), "KRW");
        given(projectFacade.findRateCardByRoleRateId(be)).willReturn(Optional.of(card));
        EstimateLine a1 = EstimateLine.create(itemA1, be, UUID.randomUUID(), "BE", new BigDecimal("2.75"),
                BigDecimal.valueOf(250000), BigDecimal.valueOf(400000), null, "DRAFT", UUID.randomUUID(), fixedNow);
        EstimateLine a2 = EstimateLine.create(itemA2, fe, UUID.randomUUID(), "FE", new BigDecimal("2.00"),
                BigDecimal.valueOf(220000), BigDecimal.valueOf(350000), null, "CONFIRMED", UUID.randomUUID(), fixedNow);
        EstimateLine b = EstimateLine.create(itemB, be, UUID.randomUUID(), "BE", new BigDecimal("1.00"),
                BigDecimal.valueOf(250000), BigDecimal.valueOf(400000), null, "CONFIRMED", UUID.randomUUID(), fixedNow);
        given(estimateLineRepository.findByRequestItemIdIn(anyCollection())).willReturn(List.of(a1, a2, b));

        var briefs = estimateService.briefs(Map.of(reviewA, List.of(itemA1, itemA2), reviewB, List.of(itemB),
                reviewEmpty, List.of(UUID.randomUUID())));

        assertThat(briefs).containsOnlyKeys(reviewA, reviewB);
        var a = briefs.get(reviewA);
        assertThat(a.totalMd()).isEqualByComparingTo("4.75");
        assertThat(a.totalHours()).isEqualByComparingTo("38");
        assertThat(a.totalCost()).isEqualByComparingTo("1127500");
        assertThat(a.currency()).isEqualTo("KRW");
        assertThat(a.confirmed()).isFalse();
        assertThat(briefs.get(reviewB).confirmed()).isTrue();
        verify(projectFacade, org.mockito.Mockito.times(1)).findRateCardByRoleRateId(any());
    }

    @Test
    @DisplayName("목록 카드 산정 요약: 단가표 통화를 확인하지 못하면 원가는 비우고 공수만 낸다")
    void briefsHideCostWithoutCurrency() {
        UUID review = UUID.randomUUID(), item = UUID.randomUUID(), roleRate = UUID.randomUUID();
        given(projectFacade.findRateCardByRoleRateId(roleRate)).willReturn(Optional.empty());
        given(estimateLineRepository.findByRequestItemIdIn(anyCollection())).willReturn(List.of(EstimateLine.create(item,
                roleRate, UUID.randomUUID(), "BE", BigDecimal.ONE, BigDecimal.valueOf(250000), BigDecimal.valueOf(400000),
                null, "DRAFT", UUID.randomUUID(), fixedNow)));

        var brief = estimateService.briefs(Map.of(review, List.of(item))).get(review);

        assertThat(brief.totalCost()).isNull();
        assertThat(brief.totalHours()).isEqualByComparingTo("8");
    }
}
