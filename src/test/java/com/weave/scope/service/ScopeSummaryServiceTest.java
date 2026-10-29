package com.weave.scope.service;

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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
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

    private PmJudgment judgment(UUID requestItemId, ScopeStatus status) {
        return PmJudgment.create(requestItemId, UUID.randomUUID(), status, "사유", OffsetDateTime.now(ZoneOffset.UTC));
    }
}
