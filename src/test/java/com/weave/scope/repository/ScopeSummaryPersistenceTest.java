package com.weave.scope.repository;

import com.weave.scope.dto.ScopeSummaryResponse;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.entity.enums.ScopeStatus;
import com.weave.scope.service.ScopeSummaryService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C-11 항목별 최근 판단 쿼리(PostgreSQL DISTINCT ON)와 PM 집계를 로컬 Postgres에서 확인한다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(ScopeSummaryService.class)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ScopeSummaryPersistenceTest {

    @Autowired
    private PmJudgmentRepository pmJudgmentRepository;

    @Autowired
    private ScopeSummaryService scopeSummaryService;

    @Autowired
    private EntityManager entityManager;

    private final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

    @Test
    @DisplayName("요청 항목마다 가장 최근 판단 1건만 가져오고, 목록에 없는 항목은 섞이지 않는다")
    void latestJudgmentPerItem() {
        UUID itemA = UUID.randomUUID();
        UUID itemB = UUID.randomUUID();
        save(itemA, ScopeStatus.UNCLEAR, now.minusDays(2));
        PmJudgment latestA = save(itemA, ScopeStatus.OUT_OF_SCOPE, now);
        PmJudgment onlyB = save(itemB, ScopeStatus.IN_SCOPE, now.minusDays(1));
        save(UUID.randomUUID(), ScopeStatus.IN_SCOPE, now);  // 다른 항목
        entityManager.flush();
        entityManager.clear();

        List<PmJudgment> latest = pmJudgmentRepository.findLatestByRequestItemIds(List.of(itemA, itemB, UUID.randomUUID()));

        assertThat(latest).extracting(PmJudgment::getPmJudgmentId)
                .containsExactlyInAnyOrder(latestA.getPmJudgmentId(), onlyB.getPmJudgmentId());
    }

    @Test
    @DisplayName("같은 시각에 판단이 두 건이면 C-10 이력의 첫 번째(현재 판단)와 같은 판단을 고른다")
    void sameTimeUsesSameOrderAsHistory() {
        UUID item = UUID.randomUUID();
        save(item, ScopeStatus.IN_SCOPE, now);
        save(item, ScopeStatus.OUT_OF_SCOPE, now);
        entityManager.flush();
        entityManager.clear();

        UUID current = pmJudgmentRepository.findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(item).get(0).getPmJudgmentId();
        List<PmJudgment> latest = pmJudgmentRepository.findLatestByRequestItemIds(List.of(item));

        assertThat(latest).extracting(PmJudgment::getPmJudgmentId).containsExactly(current);
    }

    @Test
    @DisplayName("판단을 바꾼 항목은 최근 판단 기준으로 집계된다")
    void summarizePmUsesLatestJudgment() {
        UUID changed = UUID.randomUUID();
        UUID outOfScope = UUID.randomUUID();
        UUID unjudged = UUID.randomUUID();
        save(changed, ScopeStatus.OUT_OF_SCOPE, now.minusDays(1));
        save(changed, ScopeStatus.IN_SCOPE, now);
        save(outOfScope, ScopeStatus.OUT_OF_SCOPE, now);
        entityManager.flush();
        entityManager.clear();

        ScopeSummaryResponse.PmSummary pm = scopeSummaryService.summarizePm(List.of(changed, outOfScope, unjudged));

        assertThat(pm).isEqualTo(new ScopeSummaryResponse.PmSummary(2, 1, 1, 0, 1));
    }

    private PmJudgment save(UUID requestItemId, ScopeStatus status, OffsetDateTime judgedAt) {
        return pmJudgmentRepository.save(PmJudgment.create(requestItemId, UUID.randomUUID(), status, "사유", judgedAt));
    }
}
