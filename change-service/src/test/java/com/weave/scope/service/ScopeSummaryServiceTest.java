package com.weave.scope.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.dto.ScopeSummary;
import com.weave.scope.dto.ScopeSummaryQuery;
import com.weave.scope.dto.ScopeSummaryResponse;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.repository.PmJudgmentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScopeSummaryServiceTest {

    @Mock
    private PmJudgmentRepository pmJudgmentRepository;

    @Mock
    private ScopeAccessChecker scopeAccessChecker;

    @Mock
    private AiAnalysisFacade aiAnalysisFacade;

    @Spy
    private ScopeAnalysisResultReader resultReader = new ScopeAnalysisResultReader();

    @InjectMocks
    private ScopeSummaryService scopeSummaryService;

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final OffsetDateTime NOW = OffsetDateTime.now(ZoneOffset.UTC);

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("항목별 최근 판단을 상태별로 세고, 판단 없는 항목은 unjudged로 센다")
    void summarizePmCountsLatestJudgmentsByStatus() {
        List<UUID> itemIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(pmJudgmentRepository.findLatestByRequestItemIds(itemIds)).thenReturn(List.of(
                judgment(itemIds.get(0), ScopeStatus.OUT_OF_SCOPE),
                judgment(itemIds.get(1), ScopeStatus.OUT_OF_SCOPE),
                judgment(itemIds.get(2), ScopeStatus.UNCLEAR)));

        ScopeSummaryResponse.PmSummary pm = scopeSummaryService.summarizePm(itemIds);

        assertThat(pm.judgedItems()).isEqualTo(3);
        assertThat(pm.inScope()).isZero();
        assertThat(pm.outOfScope()).isEqualTo(2);
        assertThat(pm.unclear()).isEqualTo(1);
        assertThat(pm.unjudged()).isEqualTo(2);
    }

    @Test
    @DisplayName("항목이 없으면 모두 0이고 판단을 조회하지 않는다")
    void summarizePmWithoutItemsIsZero() {
        ScopeSummaryResponse.PmSummary pm = scopeSummaryService.summarizePm(List.of());

        assertThat(pm).isEqualTo(new ScopeSummaryResponse.PmSummary(0, 0, 0, 0, 0));
        verify(pmJudgmentRepository, never()).findLatestByRequestItemIds(anyCollection());
    }

    @Test
    @DisplayName("CR 범위 요약: B 현재 검토 버전의 항목으로 PM 판단을 집계한다 (분석이 없으면 AI 집계 null)")
    void summarizeCountsCurrentReviewItems() {
        UUID changeRequestId = UUID.randomUUID();
        UUID reviewVersionId = UUID.randomUUID();
        List<UUID> itemIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        givenCurrent(changeRequestId, reviewVersionId, itemIds);
        when(pmJudgmentRepository.findLatestByRequestItemIds(itemIds)).thenReturn(List.of(
                judgment(itemIds.get(0), ScopeStatus.IN_SCOPE),
                judgment(itemIds.get(1), ScopeStatus.OUT_OF_SCOPE)));
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), "SCOPE")).thenReturn(Map.of());

        ScopeSummaryResponse response = scopeSummaryService.summarize(PROJECT_ID, changeRequestId, ACTOR_ID);

        assertThat(response.changeRequestId()).isEqualTo(changeRequestId);
        assertThat(response.reviewVersionId()).isEqualTo(reviewVersionId);
        assertThat(response.totalItems()).isEqualTo(3);
        assertThat(response.pm()).isEqualTo(new ScopeSummaryResponse.PmSummary(2, 1, 1, 0, 1));
        assertThat(response.ai()).isNull();
    }

    @Test
    @DisplayName("CR 범위 요약: 최근 완료 분석의 라벨별 건수, 분석 안 된 항목, PM 판단과 다른 항목을 센다")
    void summarizeCountsAiLabels() {
        UUID changeRequestId = UUID.randomUUID();
        UUID reviewVersionId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        // 0: AI 범위 밖 = PM 범위 밖, 1: AI 이미 합의(=범위 안) vs PM 범위 밖 → 다름,
        // 2: AI 불명확 (PM 판단 없음), 3: AI 범위 안 vs PM 범위 안, 4: 분석 결과에 없음 (분석 뒤 추가된 항목)
        List<UUID> itemIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        givenCurrent(changeRequestId, reviewVersionId, itemIds);
        when(pmJudgmentRepository.findLatestByRequestItemIds(itemIds)).thenReturn(List.of(
                judgment(itemIds.get(0), ScopeStatus.OUT_OF_SCOPE),
                judgment(itemIds.get(1), ScopeStatus.OUT_OF_SCOPE),
                judgment(itemIds.get(3), ScopeStatus.IN_SCOPE),
                judgment(itemIds.get(4), ScopeStatus.UNCLEAR)));
        // 결과에 있지만 지금 검토 버전에 없는 항목은 세지 않는다
        ObjectNode result = result(
                itemIds.get(0), "out_of_scope",
                itemIds.get(1), "approved_change",
                itemIds.get(2), "unclear",
                itemIds.get(3), "in_scope",
                UUID.randomUUID(), "out_of_scope");
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), "SCOPE")).thenReturn(Map.of(
                reviewVersionId, new LatestAnalysisView(reviewVersionId, "COMPLETED", completed(analysisId, reviewVersionId, result))));

        ScopeSummaryResponse.AiSummary ai = scopeSummaryService.summarize(PROJECT_ID, changeRequestId, ACTOR_ID).ai();

        assertThat(ai).isEqualTo(new ScopeSummaryResponse.AiSummary(analysisId, NOW, 1, 1, 1, 1, 1, 1));
    }

    @Test
    @DisplayName("CR 범위 요약: 재분석 중이면 직전 완료 분석으로 집계한다")
    void summarizeInProgressUsesPreviousCompleted() {
        UUID changeRequestId = UUID.randomUUID();
        UUID reviewVersionId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        givenCurrent(changeRequestId, reviewVersionId, List.of(itemId));
        when(pmJudgmentRepository.findLatestByRequestItemIds(List.of(itemId))).thenReturn(List.of());
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), "SCOPE")).thenReturn(Map.of(
                reviewVersionId, new LatestAnalysisView(reviewVersionId, "QUEUED",
                        completed(analysisId, reviewVersionId, result(itemId, "out_of_scope")))));

        ScopeSummaryResponse.AiSummary ai = scopeSummaryService.summarize(PROJECT_ID, changeRequestId, ACTOR_ID).ai();

        assertThat(ai.aiAnalysisId()).isEqualTo(analysisId);
        assertThat(ai.outOfScope()).isEqualTo(1);
    }

    @Test
    @DisplayName("CR 범위 요약: 첫 분석이 진행 중이면 AI 집계 null")
    void summarizeFirstAnalysisInProgress() {
        UUID changeRequestId = UUID.randomUUID();
        UUID reviewVersionId = UUID.randomUUID();
        givenCurrent(changeRequestId, reviewVersionId, List.of(UUID.randomUUID()));
        when(pmJudgmentRepository.findLatestByRequestItemIds(anyCollection())).thenReturn(List.of());
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), "SCOPE")).thenReturn(Map.of(
                reviewVersionId, new LatestAnalysisView(reviewVersionId, "QUEUED", null)));

        assertThat(scopeSummaryService.summarize(PROJECT_ID, changeRequestId, ACTOR_ID).ai()).isNull();
    }

    @Test
    @DisplayName("CR 범위 요약: 검토 전 CR은 검토 버전 null, 항목 0건이고 판단·분석을 조회하지 않는다")
    void summarizeChangeRequestWithoutReview() {
        UUID changeRequestId = UUID.randomUUID();
        givenCurrent(changeRequestId, null, List.of());

        ScopeSummaryResponse response = scopeSummaryService.summarize(PROJECT_ID, changeRequestId, ACTOR_ID);

        assertThat(response.reviewVersionId()).isNull();
        assertThat(response.totalItems()).isZero();
        assertThat(response.pm().unjudged()).isZero();
        assertThat(response.ai()).isNull();
        verify(pmJudgmentRepository, never()).findLatestByRequestItemIds(anyCollection());
        verifyNoInteractions(aiAnalysisFacade);
    }

    @Test
    @DisplayName("CR 범위 요약: CR 확인(권한·소속)이 실패하면 그 예외를 그대로 던지고 판단·분석을 조회하지 않는다")
    void summarizeAccessFailureStops() {
        UUID changeRequestId = UUID.randomUUID();
        doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다."))
                .when(scopeAccessChecker).requireChangeRequest(ACTOR_ID, PROJECT_ID, changeRequestId);

        assertThatThrownBy(() -> scopeSummaryService.summarize(PROJECT_ID, changeRequestId, ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.NOT_FOUND);
        verify(pmJudgmentRepository, never()).findLatestByRequestItemIds(anyCollection());
        verifyNoInteractions(aiAnalysisFacade);
    }

    @Test
    @DisplayName("여러 CR을 CR별로 집계하고, 판단은 모든 CR의 항목을 한 번에 조회한다")
    void summarizeAllCountsPerChangeRequestWithOneQuery() {
        UUID crA = UUID.randomUUID();
        UUID crB = UUID.randomUUID();
        UUID versionA = UUID.randomUUID();
        UUID versionB = UUID.randomUUID();
        List<UUID> itemsA = List.of(UUID.randomUUID(), UUID.randomUUID());
        List<UUID> itemsB = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        Set<UUID> allItems = Set.of(itemsA.get(0), itemsA.get(1), itemsB.get(0), itemsB.get(1), itemsB.get(2));
        when(pmJudgmentRepository.findLatestByRequestItemIds(argThat(ids -> Set.copyOf(ids).equals(allItems)))).thenReturn(List.of(
                judgment(itemsA.get(0), ScopeStatus.IN_SCOPE),
                judgment(itemsB.get(0), ScopeStatus.OUT_OF_SCOPE),
                judgment(itemsB.get(1), ScopeStatus.UNCLEAR)));

        Map<UUID, ScopeSummary> summaries = scopeSummaryService.summarizeAll(List.of(
                new ScopeSummaryQuery(crA, versionA, itemsA),
                new ScopeSummaryQuery(crB, versionB, itemsB)));

        assertThat(summaries.keySet()).containsExactly(crA, crB);
        ScopeSummary a = summaries.get(crA);
        assertThat(a.reviewVersionId()).isEqualTo(versionA);
        assertThat(a.totalItems()).isEqualTo(2);
        assertThat(a.pm()).isEqualTo(new ScopeSummaryResponse.PmSummary(1, 1, 0, 0, 1));
        ScopeSummary b = summaries.get(crB);
        assertThat(b.reviewVersionId()).isEqualTo(versionB);
        assertThat(b.totalItems()).isEqualTo(3);
        assertThat(b.pm()).isEqualTo(new ScopeSummaryResponse.PmSummary(2, 0, 1, 1, 1));
        assertThat(b.items()).containsExactly(
                new ScopeSummary.ItemStatus(itemsB.get(0), ScopeStatus.OUT_OF_SCOPE, null),
                new ScopeSummary.ItemStatus(itemsB.get(1), ScopeStatus.UNCLEAR, null),
                new ScopeSummary.ItemStatus(itemsB.get(2), null, null));
        verify(pmJudgmentRepository, times(1)).findLatestByRequestItemIds(anyCollection());
    }

    @Test
    @DisplayName("분석한 적 없는 검토 버전은 AI 집계와 범위 분석 상태가 null이다")
    void summarizeAllWithoutAiAnalysis() {
        UUID cr = UUID.randomUUID();
        UUID reviewVersionId = UUID.randomUUID();
        List<UUID> items = List.of(UUID.randomUUID());
        when(pmJudgmentRepository.findLatestByRequestItemIds(anyCollection())).thenReturn(List.of());
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), "SCOPE")).thenReturn(Map.of());

        ScopeSummary summary = scopeSummaryService.summarizeAll(List.of(new ScopeSummaryQuery(cr, reviewVersionId, items))).get(cr);

        assertThat(summary.ai()).isNull();
        assertThat(summary.analysisStatus()).isNull();
    }

    @Test
    @DisplayName("여러 CR의 AI 집계·분석 상태를 검토 버전별 최근 분석 한 번 조회로 채운다")
    void summarizeAllFillsAiWithOneCall() {
        UUID crA = UUID.randomUUID();
        UUID crB = UUID.randomUUID();
        UUID crC = UUID.randomUUID();
        UUID versionA = UUID.randomUUID();
        UUID versionB = UUID.randomUUID();
        UUID analysisA = UUID.randomUUID();
        UUID itemA = UUID.randomUUID();
        UUID itemB = UUID.randomUUID();
        when(pmJudgmentRepository.findLatestByRequestItemIds(anyCollection())).thenReturn(List.of());
        when(aiAnalysisFacade.getLatestAnalyses(List.of(versionA, versionB), "SCOPE")).thenReturn(Map.of(
                versionA, new LatestAnalysisView(versionA, "COMPLETED", completed(analysisA, versionA, result(itemA, "unclear"))),
                versionB, new LatestAnalysisView(versionB, "QUEUED", null)));

        Map<UUID, ScopeSummary> summaries = scopeSummaryService.summarizeAll(List.of(
                new ScopeSummaryQuery(crA, versionA, List.of(itemA)),
                new ScopeSummaryQuery(crB, versionB, List.of(itemB)),
                new ScopeSummaryQuery(crC, null, List.of())));

        assertThat(summaries.get(crA).analysisStatus()).isEqualTo("COMPLETED");
        assertThat(summaries.get(crA).ai()).isEqualTo(new ScopeSummaryResponse.AiSummary(analysisA, NOW, 0, 0, 1, 0, 0, 0));
        assertThat(summaries.get(crA).items()).containsExactly(new ScopeSummary.ItemStatus(itemA, null, AiScopeLabel.UNCLEAR));
        assertThat(summaries.get(crB).analysisStatus()).isEqualTo("QUEUED");
        assertThat(summaries.get(crB).ai()).isNull();
        assertThat(summaries.get(crC).analysisStatus()).isNull();
        assertThat(summaries.get(crC).ai()).isNull();
        verify(aiAnalysisFacade, times(1)).getLatestAnalyses(anyCollection(), any());
    }

    @Test
    @DisplayName("검토 미시작 CR은 검토 버전 null, 항목 0건으로 나오고 판단을 조회하지 않는다")
    void summarizeAllNotStartedChangeRequest() {
        UUID cr = UUID.randomUUID();

        Map<UUID, ScopeSummary> summaries = scopeSummaryService.summarizeAll(List.of(new ScopeSummaryQuery(cr, null, List.of())));

        assertThat(summaries.get(cr)).isEqualTo(new ScopeSummary(cr, null, 0,
                new ScopeSummaryResponse.PmSummary(0, 0, 0, 0, 0), null, null, List.of()));
        verify(pmJudgmentRepository, never()).findLatestByRequestItemIds(anyCollection());
        verifyNoInteractions(aiAnalysisFacade);
    }

    @Test
    @DisplayName("빈 목록이면 빈 Map을 돌려준다")
    void summarizeAllEmptyQueries() {
        assertThat(scopeSummaryService.summarizeAll(List.of())).isEmpty();
        verify(pmJudgmentRepository, never()).findLatestByRequestItemIds(anyCollection());
    }

    @Test
    @DisplayName("같은 CR ID가 두 번 오면 IllegalArgumentException")
    void summarizeAllDuplicateChangeRequestId() {
        UUID cr = UUID.randomUUID();

        assertThatThrownBy(() -> scopeSummaryService.summarizeAll(List.of(
                new ScopeSummaryQuery(cr, UUID.randomUUID(), List.of()),
                new ScopeSummaryQuery(cr, UUID.randomUUID(), List.of()))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("CR ID나 항목 ID 목록이 null이면 IllegalArgumentException")
    void summarizeAllNullFields() {
        assertThatThrownBy(() -> scopeSummaryService.summarizeAll(List.of(new ScopeSummaryQuery(null, null, List.of()))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scopeSummaryService.summarizeAll(List.of(new ScopeSummaryQuery(UUID.randomUUID(), null, null))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void givenCurrent(UUID changeRequestId, UUID reviewVersionId, List<UUID> itemIds) {
        when(scopeAccessChecker.requireChangeRequest(ACTOR_ID, PROJECT_ID, changeRequestId))
                .thenReturn(new CurrentReviewItems(changeRequestId, PROJECT_ID, reviewVersionId, itemIds));
    }

    private AiAnalysisView completed(UUID analysisId, UUID reviewVersionId, ObjectNode result) {
        return new AiAnalysisView(analysisId, reviewVersionId, "SCOPE", "COMPLETED", null, result, null, false,
                ACTOR_ID, NOW.minusMinutes(1), NOW);
    }

    // (항목 ID, 라벨) 쌍으로 최소 AI 결과 JSON (스키마 0.3.0). 라벨 규칙 확인은 결과 처리기 몫이라 근거는 비워 둔다
    private ObjectNode result(Object... itemAndLabel) {
        ObjectNode result = objectMapper.createObjectNode();
        result.putObject("meta").put("schema_version", "0.3.0");
        result.put("status", "READY_FOR_REVIEW");
        ArrayNode assessments = result.putArray("assessments");
        for (int i = 0; i < itemAndLabel.length; i += 2) {
            ObjectNode assessment = assessments.addObject();
            assessment.put("item_id", itemAndLabel[i].toString());
            assessment.put("label", (String) itemAndLabel[i + 1]);
            assessment.putArray("evidence");
        }
        return result;
    }

    private PmJudgment judgment(UUID requestItemId, ScopeStatus status) {
        return PmJudgment.create(requestItemId, UUID.randomUUID(), status, "사유", OffsetDateTime.now(ZoneOffset.UTC));
    }
}
