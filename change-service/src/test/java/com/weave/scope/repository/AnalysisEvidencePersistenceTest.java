package com.weave.scope.repository;

import com.weave.scope.entity.ItemEvidence;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.scope.entity.enums.EvidenceOrigin;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ContextConfiguration;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C-04 분석 하나의 AI 근거 조회 쿼리를 로컬 Postgres에서 확인한다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@DataJpaTest
@ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class AnalysisEvidencePersistenceTest {

    @Autowired
    private ItemEvidenceRepository itemEvidenceRepository;

    @Autowired
    private EntityManager entityManager;

    private final UUID aiAnalysisId = UUID.randomUUID();
    private final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

    @Test
    @DisplayName("분석 하나의 AI 근거만 추가 순으로 조회한다 (제외된 근거 포함)")
    void findsEvidencesOfAnalysisInOrder() {
        UUID itemId = UUID.randomUUID();
        ItemEvidence second = itemEvidenceRepository.save(
                ItemEvidence.createAi(itemId, UUID.randomUUID(), aiAnalysisId, "두 번째", true, now.plusSeconds(1)));
        ItemEvidence first = itemEvidenceRepository.save(
                ItemEvidence.createAi(itemId, UUID.randomUUID(), aiAnalysisId, "첫 번째", false, now));
        first.exclude("제외 사유", UUID.randomUUID(), now.plusSeconds(2));
        // 다른 분석의 근거, 수동 근거는 나오지 않는다
        itemEvidenceRepository.save(ItemEvidence.createAi(itemId, UUID.randomUUID(), UUID.randomUUID(), "다른 분석", true, now));
        itemEvidenceRepository.save(ItemEvidence.createManual(itemId, UUID.randomUUID(), "수동", null, true, UUID.randomUUID(), now));
        entityManager.flush();
        entityManager.clear();

        List<ItemEvidence> found = itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(aiAnalysisId);

        assertThat(found).extracting(ItemEvidence::getItemEvidenceId)
                .containsExactly(first.getItemEvidenceId(), second.getItemEvidenceId());
        assertThat(found).allMatch(e -> e.getEvidenceOrigin() == EvidenceOrigin.AI && e.getCreatedBy() == null);
        assertThat(found.get(0).getExcludedAt()).isNotNull();
    }
}
