package com.weave.scope;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.scope.integration.ScopeIdentityGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.repository.PmJudgmentRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C-11 통합 테스트: 앱 전체 + 로컬 Postgres로 HTTP 요청부터 응답까지 확인한다.
 * G 권한·AI 분석, B 현재 검토 버전 항목은 Mock (집계 경우별 검증은 ScopeSummaryServiceTest·ScopeSummaryPersistenceTest).
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@SpringBootTest(classes = ChangeServiceApplication.class)
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ScopeSummaryIntegrationTest {

    private static final String URL = "/api/v1/projects/{projectId}/change-requests/{changeRequestId}/scope-summary";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PmJudgmentRepository pmJudgmentRepository;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private ScopeIdentityGateway scopeIdentityGateway;

    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;

    // 분석이 없으면 빈 Map (Mock 기본값) → ai null
    @MockitoBean
    private AiAnalysisFacade aiAnalysisFacade;

    private final UUID projectId = UUID.randomUUID();
    private final UUID changeRequestId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    // 요청자 (G CurrentMember). 401 테스트는 Optional.empty()로 바꾼다
    @MockitoBean
    private CurrentMemberProvider currentMemberProvider;

    @BeforeEach
    void setUpCurrentMember() {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.of(
                new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), actorId, CompanyRole.PM)));
    }

    @Test
    @DisplayName("B 현재 검토 버전의 항목으로 PM 판단을 집계한다 (분석이 없으면 AI 집계 null)")
    void summaryCountsCurrentReviewItems() throws Exception {
        UUID reviewVersionId = UUID.randomUUID();
        UUID judged = UUID.randomUUID();
        UUID unjudged = UUID.randomUUID();
        when(changeRequestFacade.getCurrentReviewItems(changeRequestId))
                .thenReturn(new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of(judged, unjudged)));
        pmJudgmentRepository.save(PmJudgment.create(judged, actorId, ScopeStatus.OUT_OF_SCOPE, "범위 밖",
                OffsetDateTime.now(ZoneOffset.UTC)));
        entityManager.flush();

        mockMvc.perform(get(URL, projectId, changeRequestId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changeRequestId").value(changeRequestId.toString()))
                .andExpect(jsonPath("$.reviewVersionId").value(reviewVersionId.toString()))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.pm.judgedItems").value(1))
                .andExpect(jsonPath("$.pm.outOfScope").value(1))
                .andExpect(jsonPath("$.pm.unjudged").value(1))
                .andExpect(jsonPath("$.ai").doesNotExist());
    }

    @Test
    @DisplayName("최근 완료 범위 분석의 라벨을 세고 PM 판단과 다른 항목을 센다")
    void summaryCountsAiLabels() throws Exception {
        UUID reviewVersionId = UUID.randomUUID();
        UUID judged = UUID.randomUUID();
        UUID unjudged = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        when(changeRequestFacade.getCurrentReviewItems(changeRequestId))
                .thenReturn(new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of(judged, unjudged)));
        pmJudgmentRepository.save(PmJudgment.create(judged, actorId, ScopeStatus.IN_SCOPE, "범위 안",
                OffsetDateTime.now(ZoneOffset.UTC)));
        entityManager.flush();
        ObjectNode result = new ObjectMapper().createObjectNode();
        result.putObject("meta").put("schema_version", "0.3.0");
        result.putArray("assessments").addObject().put("item_id", judged.toString()).put("label", "out_of_scope");
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), "SCOPE")).thenReturn(Map.of(reviewVersionId,
                new LatestAnalysisView(reviewVersionId, "COMPLETED", new AiAnalysisView(analysisId, reviewVersionId, "SCOPE",
                        "COMPLETED", null, result, null, false, actorId, OffsetDateTime.now(ZoneOffset.UTC),
                        OffsetDateTime.now(ZoneOffset.UTC)))));

        mockMvc.perform(get(URL, projectId, changeRequestId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ai.aiAnalysisId").value(analysisId.toString()))
                .andExpect(jsonPath("$.ai.outOfScope").value(1))
                .andExpect(jsonPath("$.ai.notAnalyzed").value(1))
                .andExpect(jsonPath("$.ai.mismatched").value(1));
    }

    @Test
    @DisplayName("검토 전 CR은 검토 버전 null, 항목 0건으로 나온다")
    void summaryOfChangeRequestWithoutReview() throws Exception {
        when(changeRequestFacade.getCurrentReviewItems(changeRequestId))
                .thenReturn(new CurrentReviewItems(changeRequestId, projectId, null, List.of()));

        mockMvc.perform(get(URL, projectId, changeRequestId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewVersionId").doesNotExist())
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.pm.unjudged").value(0));
    }
}
