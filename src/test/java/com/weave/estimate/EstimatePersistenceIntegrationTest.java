package com.weave.estimate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.facade.CommonFacade;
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
import com.weave.project.dto.JobRoleResponse;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.facade.ProjectFacade;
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
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({EstimateService.class, EstimateFacade.class, EstimatePersistenceIntegrationTest.Config.class})
class EstimatePersistenceIntegrationTest {

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(OffsetDateTime.parse("2026-11-12T10:00:00Z").toInstant(), ZoneOffset.UTC);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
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
    private ProjectFacade projectFacade;
    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;
    @MockitoBean
    private CommonFacade commonFacade;
    @MockitoBean
    private AgreementFacade agreementFacade;

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID projectId = UUID.randomUUID();
    private final UUID reviewVersionId = UUID.randomUUID();
    private final UUID requestItemId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID roleRateBeId = UUID.randomUUID();
    private final UUID jobRoleBeId = UUID.randomUUID();
    private RateCardResponse rateCard;

    @BeforeEach
    void setUp() {
        RoleRateResponse beRate = new RoleRateResponse(
                roleRateBeId, jobRoleBeId, JobRoleCode.BE, "백엔드 개발자",
                BigDecimal.valueOf(400000), BigDecimal.valueOf(600000)
        );
        rateCard = new RateCardResponse(
                UUID.randomUUID(), 1, LocalDate.of(2026, 1, 1), BigDecimal.valueOf(8),
                "KRW", List.of(beRate), OffsetDateTime.now(), actorId
        );

        ReviewContext review = new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, UUID.randomUUID(), 1, false);
        given(changeRequestFacade.getReviewContext(reviewVersionId)).willReturn(review);
        given(projectFacade.findCurrentRateCard(projectId)).willReturn(Optional.of(rateCard));
        given(projectFacade.getJobRolesByProject(projectId)).willReturn(List.of(
                new JobRoleResponse(jobRoleBeId, JobRoleCode.BE, "백엔드 개발자")
        ));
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
        l1.putArray("item_ids").add(requestItemId.toString());

        List<EstimateLineResponse> synced = estimateService.syncEstimateLinesFromAgent3(reviewVersionId, a3Output, actorId);
        assertThat(synced).hasSize(1);
        UUID savedLineId = synced.get(0).estimateLineId();

        // 실제 DB 조회 검증
        List<EstimateLine> persistedLines = estimateLineRepository.findByRequestItemIdIn(List.of(requestItemId));
        assertThat(persistedLines).hasSize(1);
        assertThat(persistedLines.get(0).getTask()).isEqualTo("실제 DB 저장 검증 작업");
        assertThat(persistedLines.get(0).getEstimatedMd()).isEqualByComparingTo("2.5");
        assertThat(persistedLines.get(0).getEstimateStatus()).isEqualTo("DRAFT");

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
}
