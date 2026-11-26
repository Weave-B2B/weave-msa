package com.weave.scope.repository;

import com.weave.scope.dto.ScopeStatus;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.JudgmentEvidence;
import com.weave.scope.entity.PmJudgment;
import jakarta.persistence.EntityManager;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ContextConfiguration;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C-10 판단 이력 조회 쿼리를 로컬 Postgres에서 확인한다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@DataJpaTest
@ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class JudgmentHistoryPersistenceTest {

    @Autowired
    private PmJudgmentRepository pmJudgmentRepository;

    @Autowired
    private JudgmentEvidenceRepository judgmentEvidenceRepository;

    @Autowired
    private ItemEvidenceRepository itemEvidenceRepository;

    @Autowired
    private EntityManager entityManager;

    private final UUID requestItemId = UUID.randomUUID();
    private final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

    @Test
    @DisplayName("판단은 요청 항목별로 최신순, 같은 시각이면 ID 역순으로 조회된다")
    void judgmentsAreOrderedLatestFirst() {
        PmJudgment oldest = save(requestItemId, now.minusDays(2));
        PmJudgment sameTimeA = save(requestItemId, now);
        PmJudgment sameTimeB = save(requestItemId, now);
        save(UUID.randomUUID(), now.plusDays(1));  // 다른 요청 항목의 판단은 섞이지 않아야 함
        entityManager.flush();
        entityManager.clear();

        List<UUID> ids = pmJudgmentRepository.findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(requestItemId)
                .stream().map(PmJudgment::getPmJudgmentId).toList();

        assertThat(ids).hasSize(3);
        assertThat(ids.subList(0, 2)).containsExactlyInAnyOrder(sameTimeA.getPmJudgmentId(), sameTimeB.getPmJudgmentId());
        assertThat(ids.get(2)).isEqualTo(oldest.getPmJudgmentId());
        // 같은 시각인 두 판단도 다시 조회했을 때 순서가 같다 (판단 번호가 바뀌지 않음)
        assertThat(pmJudgmentRepository.findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(requestItemId)
                .stream().map(PmJudgment::getPmJudgmentId).toList()).isEqualTo(ids);
    }

    @Test
    @DisplayName("여러 판단의 선택 근거를 한 번에 가져오고, 근거 내용까지 함께 읽힌다")
    void evidencesOfManyJudgmentsInOneQuery() {
        ItemEvidence a = itemEvidenceRepository.save(evidence());
        ItemEvidence b = itemEvidenceRepository.save(evidence());
        PmJudgment latest = save(requestItemId, now);
        PmJudgment older = save(requestItemId, now.minusDays(1));
        PmJudgment noEvidence = save(requestItemId, now.minusDays(2));
        judgmentEvidenceRepository.save(JudgmentEvidence.create(latest, a));
        judgmentEvidenceRepository.save(JudgmentEvidence.create(older, a));
        judgmentEvidenceRepository.save(JudgmentEvidence.create(older, b));
        entityManager.flush();
        entityManager.clear();

        List<JudgmentEvidence> links = judgmentEvidenceRepository.findAllWithEvidenceByPmJudgmentIds(
                List.of(latest.getPmJudgmentId(), older.getPmJudgmentId(), noEvidence.getPmJudgmentId()));

        assertThat(links).hasSize(3);
        assertThat(links).filteredOn(l -> l.getPmJudgment().getPmJudgmentId().equals(older.getPmJudgmentId()))
                .extracting(l -> l.getItemEvidence().getItemEvidenceId())
                .containsExactlyInAnyOrder(a.getItemEvidenceId(), b.getItemEvidenceId());
        // join fetch로 근거가 함께 읽혀 있다 → 근거 내용을 쓸 때 판단마다 추가 조회가 생기지 않음 (N+1 없음)
        assertThat(links).allSatisfy(l -> assertThat(Hibernate.isInitialized(l.getItemEvidence())).isTrue());
    }

    private PmJudgment save(UUID itemId, OffsetDateTime judgedAt) {
        return pmJudgmentRepository.save(PmJudgment.create(itemId, UUID.randomUUID(), ScopeStatus.IN_SCOPE, "사유", judgedAt));
    }

    private ItemEvidence evidence() {
        return ItemEvidence.createManual(requestItemId, UUID.randomUUID(), "인용문", null, false,
                UUID.randomUUID(), now);
    }
}
