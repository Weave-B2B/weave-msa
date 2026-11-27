package com.weave.scope.repository;

import com.weave.scope.dto.ScopeStatus;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.JudgmentEvidence;
import com.weave.scope.entity.PmJudgment;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ERD UNIQUE 제약이 실제 DB에 걸려 있는지 로컬 Postgres에서 확인한다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@DataJpaTest
@ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class UniqueConstraintPersistenceTest {

    @Autowired
    private ItemEvidenceRepository itemEvidenceRepository;

    @Autowired
    private PmJudgmentRepository pmJudgmentRepository;

    @Autowired
    private JudgmentEvidenceRepository judgmentEvidenceRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("한 판단에 같은 근거를 두 번 연결하면 DB가 막는다")
    void sameEvidenceTwiceInOneJudgmentIsRejected() {
        UUID requestItemId = UUID.randomUUID();
        ItemEvidence evidence = itemEvidenceRepository.save(manual(requestItemId));
        PmJudgment judgment = pmJudgmentRepository.save(PmJudgment.create(
                requestItemId, UUID.randomUUID(), ScopeStatus.IN_SCOPE, null, OffsetDateTime.now(ZoneOffset.UTC)));
        judgmentEvidenceRepository.save(JudgmentEvidence.create(judgment, evidence));
        entityManager.flush();

        judgmentEvidenceRepository.save(JudgmentEvidence.create(judgment, evidence));
        assertThatThrownBy(() -> entityManager.flush())
                .hasStackTraceContaining("uk_judgment_evidence_judgment_evidence");
    }

    @Test
    @DisplayName("같은 AI 분석이 같은 요청 항목·청크에 근거를 두 번 넣으면 DB가 막는다")
    void sameAiEvidenceTwiceIsRejected() {
        UUID requestItemId = UUID.randomUUID();
        UUID chunkId = UUID.randomUUID();
        UUID aiAnalysisId = UUID.randomUUID();
        insertAiEvidence(requestItemId, chunkId, aiAnalysisId);

        assertThatThrownBy(() -> insertAiEvidence(requestItemId, chunkId, aiAnalysisId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_item_evidence_item_chunk_analysis");
    }

    @Test
    @DisplayName("수동 근거(ai_analysis_id NULL)는 UNIQUE에 걸리지 않는다 → 서비스 중복 검사가 필요한 이유")
    void manualEvidenceIsNotCoveredByUnique() {
        UUID requestItemId = UUID.randomUUID();
        UUID chunkId = UUID.randomUUID();
        itemEvidenceRepository.save(manual(requestItemId, chunkId));
        itemEvidenceRepository.save(manual(requestItemId, chunkId));
        entityManager.flush();

        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from item_evidence where request_item_id = ? and document_chunk_id = ?",
                Integer.class, requestItemId, chunkId);
        assertThat(count).isEqualTo(2);
    }

    // AI 근거 생성 메서드는 C-MQ-02 수신 구현 때 추가 예정이라 SQL로 넣는다
    private void insertAiEvidence(UUID requestItemId, UUID chunkId, UUID aiAnalysisId) {
        jdbcTemplate.update(
                "insert into item_evidence (item_evidence_id, request_item_id, document_chunk_id, ai_analysis_id,"
                        + " evidence_origin, location_verified, created_at) values (?, ?, ?, ?, 'AI', true, now())",
                UUID.randomUUID(), requestItemId, chunkId, aiAnalysisId);
    }

    private ItemEvidence manual(UUID requestItemId) {
        return manual(requestItemId, UUID.randomUUID());
    }

    private ItemEvidence manual(UUID requestItemId, UUID chunkId) {
        return ItemEvidence.createManual(requestItemId, chunkId, "인용문", null, false,
                UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC));
    }
}
