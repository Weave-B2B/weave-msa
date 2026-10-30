package com.weave.scope;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C-05·C-07·C-08 통합 테스트: 앱 전체 + 로컬 Postgres로 HTTP 요청부터 DB 저장까지 확인한다.
 * 경우별 검증은 단위 테스트가 맡고, 여기서는 대표 흐름만 본다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class EvidenceIntegrationTest {

    private static final String URL = "/api/v1/projects/{projectId}/request-items/{requestItemId}/evidences";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    private final UUID projectId = UUID.randomUUID();
    private final UUID requestItemId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID chunkId = UUID.randomUUID();

    @Test
    @DisplayName("근거를 추가하면 201과 함께 수동 근거 1건이 저장된다")
    void createSavesManualEvidence() throws Exception {
        addEvidence(chunkId)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.itemEvidenceId").isNotEmpty())
                .andExpect(jsonPath("$.requestItemId").value(requestItemId.toString()))
                .andExpect(jsonPath("$.evidenceOrigin").value("MANUAL"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
        // 테스트 트랜잭션 안이라 JPA가 아직 INSERT를 보내지 않았을 수 있다 → SQL 조회 전에 flush
        entityManager.flush();

        Integer evidences = jdbcTemplate.queryForObject(
                "select count(*) from item_evidence where request_item_id = ? and document_chunk_id = ?"
                        + " and evidence_origin = 'MANUAL' and created_by = ?",
                Integer.class, requestItemId, chunkId, actorId);
        assertThat(evidences).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 청크를 두 번 추가하면 두 번째는 409이고 근거는 1건만 남는다")
    void secondCreateWithSameChunkReturns409() throws Exception {
        addEvidence(chunkId).andExpect(status().isCreated());
        entityManager.flush();

        addEvidence(chunkId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_EVIDENCE_DUPLICATE"));
        entityManager.flush();

        Integer evidences = jdbcTemplate.queryForObject(
                "select count(*) from item_evidence where request_item_id = ? and document_chunk_id = ?",
                Integer.class, requestItemId, chunkId);
        assertThat(evidences).isEqualTo(1);
    }

    @Test
    @DisplayName("근거를 제외하면 DB에 제외 기록이 남고, 다시 제외하면 409")
    void excludeRecordsExclusionAndSecondExcludeReturns409() throws Exception {
        UUID evidenceId = createdEvidenceId(chunkId);

        excludeEvidence(evidenceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.excludedBy").value(actorId.toString()));
        entityManager.flush();

        Integer excluded = jdbcTemplate.queryForObject(
                "select count(*) from item_evidence where item_evidence_id = ? and excluded_at is not null"
                        + " and excluded_by = ? and exclusion_reason = '현재 기준선과 맞지 않음'",
                Integer.class, evidenceId, actorId);
        assertThat(excluded).isEqualTo(1);

        excludeEvidence(evidenceId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_EVIDENCE_ALREADY_EXCLUDED"));
    }

    @Test
    @DisplayName("근거를 제외한 뒤 같은 청크를 다시 추가하면 새 근거가 생기고 제외 기록은 남는다")
    void addAgainAfterExclusionCreatesNewEvidence() throws Exception {
        UUID evidenceId = createdEvidenceId(chunkId);
        excludeEvidence(evidenceId).andExpect(status().isOk());
        entityManager.flush();

        addEvidence(chunkId).andExpect(status().isCreated());
        entityManager.flush();

        Integer total = jdbcTemplate.queryForObject(
                "select count(*) from item_evidence where request_item_id = ? and document_chunk_id = ?",
                Integer.class, requestItemId, chunkId);
        Integer active = jdbcTemplate.queryForObject(
                "select count(*) from item_evidence where request_item_id = ? and document_chunk_id = ? and excluded_at is null",
                Integer.class, requestItemId, chunkId);
        assertThat(total).isEqualTo(2);
        assertThat(active).isEqualTo(1);
    }

    @Test
    @DisplayName("근거를 추가하고 제외한 뒤 상세를 조회하면 근거와 제외 정보가 나온다")
    void detailShowsEvidenceAndExclusion() throws Exception {
        UUID evidenceId = createdEvidenceId(chunkId);
        excludeEvidence(evidenceId).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/api/v1/projects/{projectId}/evidences/{evidenceId}", projectId, evidenceId)
                        .requestAttr("authenticatedCompanyMemberId", actorId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemEvidenceId").value(evidenceId.toString()))
                .andExpect(jsonPath("$.requestItemId").value(requestItemId.toString()))
                .andExpect(jsonPath("$.quote").value("리뷰·별점·사진 첨부는 최초 범위 제외"))
                .andExpect(jsonPath("$.excluded").value(true))
                .andExpect(jsonPath("$.excludedBy").value(actorId.toString()))
                .andExpect(jsonPath("$.exclusionReason").value("현재 기준선과 맞지 않음"));
    }

    @Test
    @DisplayName("없는 근거의 상세를 조회하면 404")
    void detailOfMissingEvidenceReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/projects/{projectId}/evidences/{evidenceId}", projectId, UUID.randomUUID())
                        .requestAttr("authenticatedCompanyMemberId", actorId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SCOPE_EVIDENCE_NOT_FOUND"));
    }

    private UUID createdEvidenceId(UUID documentChunkId) throws Exception {
        String body = addEvidence(documentChunkId)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        entityManager.flush();
        return UUID.fromString(JsonPath.read(body, "$.itemEvidenceId"));
    }

    private ResultActions excludeEvidence(UUID evidenceId) throws Exception {
        return mockMvc.perform(patch("/api/v1/projects/{projectId}/evidences/{evidenceId}/exclusion", projectId, evidenceId)
                .requestAttr("authenticatedCompanyMemberId", actorId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"exclusionReason\": \"현재 기준선과 맞지 않음\"}"));
    }

    private ResultActions addEvidence(UUID documentChunkId) throws Exception {
        return mockMvc.perform(post(URL, projectId, requestItemId)
                .requestAttr("authenticatedCompanyMemberId", actorId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"documentChunkId": "%s", "quote": "리뷰·별점·사진 첨부는 최초 범위 제외"}
                        """.formatted(documentChunkId)));
    }
}
