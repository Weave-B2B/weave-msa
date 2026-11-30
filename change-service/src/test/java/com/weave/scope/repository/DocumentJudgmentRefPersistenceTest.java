package com.weave.scope.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.weave.changeservice.ChangeServiceApplication;
import com.weave.scope.service.DocumentJudgmentRefService;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

@DataJpaTest
@ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(DocumentJudgmentRefService.class)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class DocumentJudgmentRefPersistenceTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DocumentJudgmentRefService service;

    @Test
    @DisplayName("청크 ID로 change 스키마의 AI 근거만 조회하고 제외·은퇴·타 프로젝트·수동 근거는 제외한다")
    void findsOnlyActiveAiEvidenceWithoutProjectChunkTable() {
        UUID project = UUID.randomUUID();
        UUID otherProject = UUID.randomUUID();
        UUID chunk = UUID.randomUUID();
        UUID excluded = UUID.randomUUID();
        UUID retired = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID manual = UUID.randomUUID();
        insert(project, chunk, false, false, "AI");
        insert(project, excluded, true, false, "AI");
        insert(project, retired, false, true, "AI");
        insert(otherProject, other, false, false, "AI");
        insert(project, manual, false, false, "MANUAL");

        var refs = service.find(project, List.of(chunk, excluded, retired, other, manual));

        assertThat(refs).hasSize(1);
        assertThat(refs.getFirst().documentChunkId()).isEqualTo(chunk);
    }

    private void insert(UUID project, UUID chunk, boolean excluded, boolean retired, String origin) {
        UUID cr = UUID.randomUUID(), version = UUID.randomUUID(), item = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO change_request(change_request_id, change_request_title, cr_number, created_at, created_by,
                    needs_reanalysis, priority, progress_status, project_id, lock_version)
                VALUES (?, '테스트', ?, ?, ?, false, 'NORMAL', 'RECEIVED', ?, 0)
                """, cr, "CR-" + Math.abs(cr.hashCode()), now, UUID.randomUUID(), project);
        jdbc.update("""
                INSERT INTO review_version(review_version_id, acceptance_required, baseline_id, completion_required,
                    created_at, created_by, project_id, review_status, review_version_no, schedule_status,
                    change_request_id, item_revision, question_revision)
                VALUES (?, false, ?, false, ?, ?, ?, 'DRAFT', 1, 'NOT_STARTED', ?, 0, 0)
                """, version, UUID.randomUUID(), now, UUID.randomUUID(), project, cr);
        jdbc.update("""
                INSERT INTO request_item(request_item_id, content, created_at, item_origin, item_type, stable_item_key,
                    review_version_id, predecessor_item_ids, retired_at)
                VALUES (?, '항목', ?, 'USER', 'GENERAL', ?, ?, '[]'::jsonb, ?)
                """, item, now, UUID.randomUUID(), version, retired ? now : null);
        jdbc.update("""
                INSERT INTO item_evidence(item_evidence_id, created_at, document_chunk_id, evidence_origin,
                    location_verified, quote, request_item_id, excluded_at)
                VALUES (?, ?, ?, ?, true, '인용', ?, ?)
                """, UUID.randomUUID(), now, chunk, origin, item, excluded ? now : null);
    }
}
