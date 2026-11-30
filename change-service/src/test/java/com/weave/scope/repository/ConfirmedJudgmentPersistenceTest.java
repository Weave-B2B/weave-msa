package com.weave.scope.repository;

import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.facade.ScopeFacade;
import com.weave.scope.service.JudgmentService;
import com.weave.scope.service.ScopeAccessChecker;
import com.weave.scope.service.ScopeAuditRecorder;
import com.weave.scope.service.ScopeSummaryService;
import com.weave.scope.service.DocumentJudgmentRefService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * ScopeFacade.getConfirmedJudgments가 로컬 Postgres에서 항목별 최근 판단을 고르는지 확인한다.
 * B 항목 목록은 Mock (C 쿼리만 검증). WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@DataJpaTest
@ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ScopeSummaryService.class, JudgmentService.class, ScopeFacade.class, ScopeAnalysisResultReader.class, DocumentJudgmentRefService.class})
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ConfirmedJudgmentPersistenceTest {

    @Autowired
    private PmJudgmentRepository pmJudgmentRepository;

    @Autowired
    private ScopeFacade scopeFacade;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;

    // JudgmentService의 권한·항목 확인·감사 기록 (이 테스트에서는 호출하지 않음)
    @MockitoBean
    private ScopeAccessChecker scopeAccessChecker;

    @MockitoBean
    private ScopeAuditRecorder scopeAuditRecorder;

    // G AI 분석 조회 (분석이 없는 것으로 둔다 → AI 값 null)
    @MockitoBean
    private AiAnalysisFacade aiAnalysisFacade;

    private final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

    @Test
    @DisplayName("Facade로 확정 판단을 조회하면 항목마다 최근 판단만, 판단 없는 항목은 null, 다른 항목 판단은 섞이지 않는다")
    void facadeReturnsLatestJudgmentPerItem() {
        UUID reviewVersionId = UUID.randomUUID();
        ReviewItemsResponse.Item changed = item();
        ReviewItemsResponse.Item unjudged = item();
        when(changeRequestFacade.getReviewItems(reviewVersionId)).thenReturn(new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                List.of(), List.of(changed, unjudged)));

        save(changed.requestItemId(), ScopeStatus.OUT_OF_SCOPE, now.minusDays(1));
        PmJudgment latest = save(changed.requestItemId(), ScopeStatus.IN_SCOPE, now);
        save(UUID.randomUUID(), ScopeStatus.UNCLEAR, now);  // 다른 검토 버전 항목
        entityManager.flush();
        entityManager.clear();

        List<ConfirmedJudgmentView> views = scopeFacade.getConfirmedJudgments(reviewVersionId);

        assertThat(views).containsExactly(
                new ConfirmedJudgmentView(changed.requestItemId(), changed.stableItemKey(), latest.getPmJudgmentId(),
                        ScopeStatus.IN_SCOPE, "사유", null, now),
                new ConfirmedJudgmentView(unjudged.requestItemId(), unjudged.stableItemKey(),
                        null, null, null, null, null));
    }

    private ReviewItemsResponse.Item item() {
        return new ReviewItemsResponse.Item(
                UUID.randomUUID(), UUID.randomUUID(), "항목 내용", null, null, null, null, null);
    }

    private PmJudgment save(UUID requestItemId, ScopeStatus status, OffsetDateTime judgedAt) {
        return pmJudgmentRepository.save(PmJudgment.create(requestItemId, UUID.randomUUID(), status, "사유", judgedAt));
    }
}
