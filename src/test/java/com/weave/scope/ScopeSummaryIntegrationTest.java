package com.weave.scope;

import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.facade.CommonFacade;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.repository.PmJudgmentRepository;
import jakarta.persistence.EntityManager;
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
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C-11 통합 테스트: 앱 전체 + 로컬 Postgres로 HTTP 요청부터 응답까지 확인한다.
 * G 권한·B 현재 검토 버전 항목은 Mock (집계 경우별 검증은 ScopeSummaryServiceTest·ScopeSummaryPersistenceTest).
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@SpringBootTest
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
    private CommonFacade commonFacade;

    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;

    private final UUID projectId = UUID.randomUUID();
    private final UUID changeRequestId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @Test
    @DisplayName("B 현재 검토 버전의 항목으로 PM 판단을 집계한다 (AI 집계는 null)")
    void summaryCountsCurrentReviewItems() throws Exception {
        UUID reviewVersionId = UUID.randomUUID();
        UUID judged = UUID.randomUUID();
        UUID unjudged = UUID.randomUUID();
        when(changeRequestFacade.getCurrentReviewItems(changeRequestId))
                .thenReturn(new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of(judged, unjudged)));
        pmJudgmentRepository.save(PmJudgment.create(judged, actorId, ScopeStatus.OUT_OF_SCOPE, "범위 밖",
                OffsetDateTime.now(ZoneOffset.UTC)));
        entityManager.flush();

        mockMvc.perform(get(URL, projectId, changeRequestId).requestAttr("authenticatedCompanyMemberId", actorId))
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
    @DisplayName("검토 전 CR은 검토 버전 null, 항목 0건으로 나온다")
    void summaryOfChangeRequestWithoutReview() throws Exception {
        when(changeRequestFacade.getCurrentReviewItems(changeRequestId))
                .thenReturn(new CurrentReviewItems(changeRequestId, projectId, null, List.of()));

        mockMvc.perform(get(URL, projectId, changeRequestId).requestAttr("authenticatedCompanyMemberId", actorId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewVersionId").doesNotExist())
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.pm.unjudged").value(0));
    }
}
