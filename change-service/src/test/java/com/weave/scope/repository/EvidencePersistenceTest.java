package com.weave.scope.repository;

import com.weave.scope.entity.ItemEvidence;
import com.weave.changeservice.ChangeServiceApplication;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C-07 중복 검사 쿼리를 로컬 Postgres에서 확인한다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@DataJpaTest
@ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class EvidencePersistenceTest {

    @Autowired
    private ItemEvidenceRepository itemEvidenceRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final UUID requestItemId = UUID.randomUUID();
    private final UUID chunkId = UUID.randomUUID();

    @Test
    @DisplayName("같은 항목·같은 청크의 제외되지 않은 근거가 있으면 중복으로 본다")
    void activeEvidenceIsDuplicate() {
        itemEvidenceRepository.save(manual(requestItemId, chunkId));
        entityManager.flush();

        assertThat(itemEvidenceRepository.existsByRequestItemIdAndDocumentChunkIdAndExcludedAtIsNull(requestItemId, chunkId))
                .isTrue();
    }

    @Test
    @DisplayName("제외된 근거만 있으면 중복이 아니다 (다시 추가 가능)")
    void excludedEvidenceIsNotDuplicate() {
        ItemEvidence evidence = itemEvidenceRepository.save(manual(requestItemId, chunkId));
        evidence.exclude("제외 사유", UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC));
        entityManager.flush();

        assertThat(itemEvidenceRepository.existsByRequestItemIdAndDocumentChunkIdAndExcludedAtIsNull(requestItemId, chunkId))
                .isFalse();
    }

    @Test
    @DisplayName("다른 항목이나 다른 청크의 근거는 중복이 아니다")
    void otherItemOrChunkIsNotDuplicate() {
        itemEvidenceRepository.save(manual(UUID.randomUUID(), chunkId));
        itemEvidenceRepository.save(manual(requestItemId, UUID.randomUUID()));
        entityManager.flush();

        assertThat(itemEvidenceRepository.existsByRequestItemIdAndDocumentChunkIdAndExcludedAtIsNull(requestItemId, chunkId))
                .isFalse();
    }

    @Test
    @DisplayName("수동 근거는 출처가 MANUAL 문자열로, ai_analysis_id는 NULL로 저장된다")
    void manualEvidenceColumns() {
        ItemEvidence evidence = itemEvidenceRepository.save(manual(requestItemId, chunkId));
        entityManager.flush();

        String origin = jdbcTemplate.queryForObject(
                "select evidence_origin from item_evidence where item_evidence_id = ?", String.class, evidence.getItemEvidenceId());
        UUID aiAnalysisId = jdbcTemplate.queryForObject(
                "select ai_analysis_id from item_evidence where item_evidence_id = ?", UUID.class, evidence.getItemEvidenceId());
        assertThat(origin).isEqualTo("MANUAL");
        assertThat(aiAnalysisId).isNull();
    }

    private ItemEvidence manual(UUID itemId, UUID documentChunkId) {
        return ItemEvidence.createManual(itemId, documentChunkId, "인용문", null, false,
                UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC));
    }
}
