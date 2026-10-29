package com.weave.scope;

import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.repository.ItemEvidenceRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C-09 통합 테스트: 앱 전체 + 로컬 Postgres로 HTTP 요청부터 DB 저장까지 확인한다.
 * 경우별 검증(400·404·409)은 단위 테스트가 맡고, 여기서는 대표 흐름만 본다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class JudgmentIntegrationTest {

    private static final String URL = "/api/v1/projects/{projectId}/request-items/{requestItemId}/judgments";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ItemEvidenceRepository itemEvidenceRepository;

    private final UUID projectId = UUID.randomUUID();
    private final UUID requestItemId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @Test
    @DisplayName("근거 없이 판단을 확정하면 201과 함께 판단 1건이 저장된다")
    void createWithoutEvidence() throws Exception {
        mockMvc.perform(post(URL, projectId, requestItemId)
                        .requestAttr("authenticatedCompanyMemberId", actorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scopeStatus\": \"UNCLEAR\", \"judgmentReason\": \"고객 확인 필요\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pmJudgmentId").isNotEmpty())
                .andExpect(jsonPath("$.requestItemId").value(requestItemId.toString()))
                .andExpect(jsonPath("$.scopeStatus").value("UNCLEAR"))
                .andExpect(jsonPath("$.judgedBy").value(actorId.toString()))
                .andExpect(jsonPath("$.judgedAt").isNotEmpty())
                .andExpect(jsonPath("$.evidenceIds").isEmpty());
        // 테스트 트랜잭션 안이라 JPA가 아직 INSERT를 보내지 않았을 수 있다 → SQL 조회 전에 flush
        entityManager.flush();

        Integer judgments = jdbcTemplate.queryForObject(
                "select count(*) from pm_judgment where request_item_id = ? and company_member_id = ? and scope_status = 'UNCLEAR'",
                Integer.class, requestItemId, actorId);
        assertThat(judgments).isEqualTo(1);
    }

    @Test
    @DisplayName("근거를 골라 판단을 확정하면 판단과 판단-근거 연결이 함께 저장된다")
    void createWithEvidence() throws Exception {
        UUID evidenceId = insertEvidence(requestItemId);

        mockMvc.perform(post(URL, projectId, requestItemId)
                        .requestAttr("authenticatedCompanyMemberId", actorId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scopeStatus": "OUT_OF_SCOPE", "judgmentReason": "기능명세 F-11 제외", "evidenceIds": ["%s"]}
                                """.formatted(evidenceId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.evidenceIds[0]").value(evidenceId.toString()));
        entityManager.flush();

        Integer links = jdbcTemplate.queryForObject(
                "select count(*) from judgment_evidence je join pm_judgment pj on pj.pm_judgment_id = je.pm_judgment_id"
                        + " where pj.request_item_id = ? and je.item_evidence_id = ?",
                Integer.class, requestItemId, evidenceId);
        assertThat(links).isEqualTo(1);
    }

    private UUID insertEvidence(UUID itemId) {
        return itemEvidenceRepository.save(ItemEvidence.createManual(itemId, UUID.randomUUID(), "인용문", null, false,
                actorId, OffsetDateTime.now(ZoneOffset.UTC))).getItemEvidenceId();
    }
}
