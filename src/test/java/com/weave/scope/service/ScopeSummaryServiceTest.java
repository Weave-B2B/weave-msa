package com.weave.scope.service;

import com.weave.scope.dto.ScopeSummary;
import com.weave.scope.dto.ScopeSummaryQuery;
import com.weave.scope.dto.ScopeSummaryResponse;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.entity.enums.ScopeStatus;
import com.weave.scope.repository.PmJudgmentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScopeSummaryServiceTest {

    @Mock
    private PmJudgmentRepository pmJudgmentRepository;

    @InjectMocks
    private ScopeSummaryService scopeSummaryService;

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
    @DisplayName("B 연동 전에는 검토 버전 null, 항목 0건, AI 집계 null로 응답한다")
    void summarizeBeforeChangeRequestLookup() {
        UUID changeRequestId = UUID.randomUUID();

        ScopeSummaryResponse response = scopeSummaryService.summarize(UUID.randomUUID(), changeRequestId);

        assertThat(response.changeRequestId()).isEqualTo(changeRequestId);
        assertThat(response.reviewVersionId()).isNull();
        assertThat(response.totalItems()).isZero();
        assertThat(response.pm().judgedItems()).isZero();
        assertThat(response.ai()).isNull();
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
        verify(pmJudgmentRepository, times(1)).findLatestByRequestItemIds(anyCollection());
    }

    @Test
    @DisplayName("AI 집계와 범위 분석 상태는 G 연동 전까지 null이다")
    void summarizeAllWithoutAiAnalysis() {
        UUID cr = UUID.randomUUID();
        List<UUID> items = List.of(UUID.randomUUID());
        when(pmJudgmentRepository.findLatestByRequestItemIds(anyCollection())).thenReturn(List.of());

        ScopeSummary summary = scopeSummaryService.summarizeAll(List.of(new ScopeSummaryQuery(cr, UUID.randomUUID(), items))).get(cr);

        assertThat(summary.ai()).isNull();
        assertThat(summary.analysisStatus()).isNull();
    }

    @Test
    @DisplayName("검토 미시작 CR은 검토 버전 null, 항목 0건으로 나오고 판단을 조회하지 않는다")
    void summarizeAllNotStartedChangeRequest() {
        UUID cr = UUID.randomUUID();

        Map<UUID, ScopeSummary> summaries = scopeSummaryService.summarizeAll(List.of(new ScopeSummaryQuery(cr, null, List.of())));

        assertThat(summaries.get(cr)).isEqualTo(new ScopeSummary(cr, null, 0,
                new ScopeSummaryResponse.PmSummary(0, 0, 0, 0, 0), null, null));
        verify(pmJudgmentRepository, never()).findLatestByRequestItemIds(anyCollection());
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

    private PmJudgment judgment(UUID requestItemId, ScopeStatus status) {
        return PmJudgment.create(requestItemId, UUID.randomUUID(), status, "사유", OffsetDateTime.now(ZoneOffset.UTC));
    }
}
