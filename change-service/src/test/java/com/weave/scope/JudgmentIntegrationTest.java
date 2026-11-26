package com.weave.scope;

import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.scope.integration.ScopeIdentityGateway;
import com.weave.scope.integration.ScopeIdentityGateway.AuditRecord;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.integration.ScopeProjectGateway.ProjectMembershipContext;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.repository.ItemEvidenceRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C-09·C-10 통합 테스트: 앱 전체 + 로컬 Postgres로 HTTP 요청부터 DB 저장까지 확인한다.
 * 경우별 검증(400·404·409)은 단위 테스트가 맡고, 여기서는 대표 흐름만 본다.
 * G 권한·감사 기록, B 요청 항목, A 회사 ID는 Mock (모든 항목이 이 프로젝트의 동결 안 된 항목). 실제 G·A·B 데이터 흐름은 Postman으로 확인한다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@SpringBootTest(classes = ChangeServiceApplication.class)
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

    @MockitoBean
    private ScopeIdentityGateway scopeIdentityGateway;

    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;

    @MockitoBean
    private ScopeProjectGateway scopeProjectGateway;

    private final UUID projectId = UUID.randomUUID();
    private final UUID requestItemId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(scopeProjectGateway.findMembershipContext(projectId))
                .thenReturn(Optional.of(new ProjectMembershipContext(projectId, UUID.randomUUID())));
        when(changeRequestFacade.getRequestItemContext(any())).thenAnswer(invocation -> new RequestItemContext(
                invocation.getArgument(0), UUID.randomUUID(), projectId, UUID.randomUUID(), UUID.randomUUID(), null));
    }

    // 요청자 (G CurrentMember). 401 테스트는 Optional.empty()로 바꾼다
    @MockitoBean
    private CurrentMemberProvider currentMemberProvider;

    @BeforeEach
    void setUpCurrentMember() {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.of(
                new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), actorId, CompanyRole.PM)));
    }

    @Test
    @DisplayName("근거 없이 판단을 확정하면 201과 함께 판단 1건이 저장된다")
    void createWithoutEvidence() throws Exception {
        mockMvc.perform(post(URL, projectId, requestItemId)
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

        ArgumentCaptor<AuditRecord> audit = ArgumentCaptor.forClass(AuditRecord.class);
        verify(scopeIdentityGateway).recordAudit(audit.capture());
        assertThat(audit.getValue().targetType()).isEqualTo("PM_JUDGMENT");
        assertThat(audit.getValue().changedBy()).isEqualTo(actorId);
    }

    @Test
    @DisplayName("근거를 골라 판단을 확정하면 판단과 판단-근거 연결이 함께 저장된다")
    void createWithEvidence() throws Exception {
        UUID evidenceId = insertEvidence(requestItemId);

        mockMvc.perform(post(URL, projectId, requestItemId)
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

    @Test
    @DisplayName("판단을 두 번 하고 근거를 제외하면, 이력 조회에서 최신순·판단 번호·제외 표시가 맞게 나온다")
    void historyShowsJudgmentsWithVersionsAndExcludedEvidence() throws Exception {
        UUID evidenceId = insertEvidence(requestItemId);
        judge("UNCLEAR", "고객 확인 필요", evidenceId);
        judge("OUT_OF_SCOPE", "기능명세 F-11 제외", null);
        mockMvc.perform(patch("/api/v1/projects/{projectId}/evidences/{evidenceId}/exclusion", projectId, evidenceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exclusionReason\": \"기준선과 맞지 않음\"}"))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get(URL, projectId, requestItemId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.judgments.length()").value(2))
                .andExpect(jsonPath("$.judgments[0].scopeStatus").value("OUT_OF_SCOPE"))
                .andExpect(jsonPath("$.judgments[0].version").value(2))
                .andExpect(jsonPath("$.judgments[0].evidences").isEmpty())
                .andExpect(jsonPath("$.judgments[1].scopeStatus").value("UNCLEAR"))
                .andExpect(jsonPath("$.judgments[1].version").value(1))
                .andExpect(jsonPath("$.judgments[1].evidences[0].itemEvidenceId").value(evidenceId.toString()))
                .andExpect(jsonPath("$.judgments[1].evidences[0].excluded").value(true))
                .andExpect(jsonPath("$.judgments[1].evidences[0].excludedAt").isNotEmpty())
                .andExpect(jsonPath("$.judgments[1].evidences[0].excludedBy").value(actorId.toString()))
                .andExpect(jsonPath("$.judgments[1].evidences[0].exclusionReason").value("기준선과 맞지 않음"));
    }

    @Test
    @DisplayName("판단이 없는 요청 항목의 이력은 빈 목록이다 (404 아님)")
    void historyIsEmptyWithoutJudgments() throws Exception {
        mockMvc.perform(get(URL, projectId, UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.judgments").isEmpty());
    }

    // 요청을 차례로 보내므로 판단 시각이 서로 다르다 (judged_at은 마이크로초 단위)
    private void judge(String scopeStatus, String reason, UUID evidenceId) throws Exception {
        String evidenceIds = evidenceId == null ? "[]" : "[\"" + evidenceId + "\"]";
        mockMvc.perform(post(URL, projectId, requestItemId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scopeStatus\": \"%s\", \"judgmentReason\": \"%s\", \"evidenceIds\": %s}"
                                .formatted(scopeStatus, reason, evidenceIds)))
                .andExpect(status().isCreated());
        entityManager.flush();
    }

    private UUID insertEvidence(UUID itemId) {
        return itemEvidenceRepository.save(ItemEvidence.createManual(itemId, UUID.randomUUID(), "인용문", null, false,
                actorId, OffsetDateTime.now(ZoneOffset.UTC))).getItemEvidenceId();
    }
}
