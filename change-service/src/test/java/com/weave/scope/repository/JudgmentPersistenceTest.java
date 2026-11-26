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
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 로컬 Postgres(weave-infra compose)에 실제로 저장해 매핑을 확인한다.
 * DB가 없는 환경에서 빌드가 깨지지 않도록 WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@DataJpaTest
@ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class JudgmentPersistenceTest {

    @Autowired
    private PmJudgmentRepository pmJudgmentRepository;

    @Autowired
    private JudgmentEvidenceRepository judgmentEvidenceRepository;

    @Autowired
    private ItemEvidenceRepository itemEvidenceRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("판단과 판단-근거 연결을 저장한다")
    void savesJudgmentAndEvidenceLink() {
        UUID requestItemId = UUID.randomUUID();
        ItemEvidence evidence = itemEvidenceRepository.save(evidence(requestItemId));

        PmJudgment judgment = pmJudgmentRepository.save(PmJudgment.create(
                requestItemId,
                UUID.randomUUID(),
                ScopeStatus.OUT_OF_SCOPE,
                "기능명세 F-11 제외",
                OffsetDateTime.now(ZoneOffset.UTC)
        ));
        judgmentEvidenceRepository.save(JudgmentEvidence.create(judgment, evidence));
        entityManager.flush();

        // enum은 상수 이름 문자열로 저장된다 (@Enumerated(STRING))
        String scopeStatus = jdbcTemplate.queryForObject(
                "select scope_status from pm_judgment where pm_judgment_id = ?", String.class, judgment.getPmJudgmentId());
        assertThat(scopeStatus).isEqualTo("OUT_OF_SCOPE");

        Integer links = jdbcTemplate.queryForObject(
                "select count(*) from judgment_evidence where pm_judgment_id = ? and item_evidence_id = ?",
                Integer.class, judgment.getPmJudgmentId(), evidence.getItemEvidenceId());
        assertThat(links).isEqualTo(1);
    }

    private ItemEvidence evidence(UUID requestItemId) {
        return ItemEvidence.createManual(requestItemId, UUID.randomUUID(), "인용문", null, false,
                UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC));
    }
}
