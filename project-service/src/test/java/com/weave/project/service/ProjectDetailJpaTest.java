package com.weave.project.service;

import com.weave.global.auth.*;
import com.weave.global.exception.*;
import com.weave.project.dto.*;
import com.weave.project.entity.*;
import com.weave.project.entity.enums.*;
import com.weave.project.integration.*;
import com.weave.project.repository.*;
import com.weave.projectservice.ProjectServiceApplication;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = "spring.datasource.hikari.pool-name=project-detail-boundary-test")
@ContextConfiguration(classes = ProjectServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ProjectService.class, ProjectAccessChecker.class, com.weave.project.facade.ProjectFacade.class,
        EffectiveRateCardSnapshotService.class})
// DataJpaTest의 기본 테스트 트랜잭션을 꺼 실제 서비스 경계와 연결 반환을 그대로 검증한다.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@DirtiesContext
@Isolated
class ProjectDetailJpaTest {
    @Autowired ProjectService service;
    @Autowired ProjectRepository projects;
    @Autowired BaselineRepository baselines;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired HikariDataSource pool;
    @MockitoBean ProjectIdentityGateway identity;
    @MockitoBean ProjectChangeRequestGateway changes;
    // 상세 조회에서 사용하지 않는 facade의 다른 기능 의존성만 대체한다.
    @MockitoBean BaselineService baselineService;
    CurrentMember member;
    UUID id, baselineId, cardId, companyVersion;
    ProjectDetailResponse expected;
    @BeforeEach void seed() {
        member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);
        companyVersion = UUID.randomUUID();
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var p = projects.saveAndFlush(Project.create(member.companyId(), "고객", "프로젝트", ContractType.FIXED_PRICE,
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "KRW", member.companyMemberId()));
            em.refresh(p); // PostgreSQL에 저장된 시각 정밀도로 전체 응답을 비교한다.
            id = p.getProjectId();
            var b = baselines.saveAndFlush(Baseline.createActive(p, 2, LocalDate.of(2026, 1, 1), "기준", member.companyMemberId()));
            baselineId = b.getBaselineId();
            var card = RateCardVersion.create(p, 3, BigDecimal.valueOf(8), "KRW", LocalDate.of(2026, 1, 1), member.companyMemberId(), true);
            em.persist(card); em.flush(); cardId = card.getRateCardVersionId();
            expected = ProjectDetailResponse.of(p, List.of(), b, RateCardResponse.of(card, List.of()),
                    ProjectDetailResponse.CumulativeImpact.notConnected(), new ProjectDetailResponse.RequestStatus(null, null, null, 2, 5),
                    new ProjectDetailResponse.Summary(5, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO), null);
        });
        when(changes.countChangeRequests(List.of(id))).thenReturn(Map.of(id, new ProjectChangeRequestGateway.ChangeRequestCount(2, 5)));
    }
    @AfterEach void cleanup() {
        jdbc.update("delete from effective_rate_card_row where snapshot_id in (select id from effective_rate_card_snapshot where project_id = ?)", id);
        jdbc.update("delete from effective_rate_card_snapshot where project_id = ?", id);
        jdbc.update("delete from company_rate_card_row where version_id = ?", companyVersion);
        jdbc.update("delete from company_rate_card_version where id = ?", companyVersion);
        jdbc.update("delete from rate_card_version where project_id = ?", id);
        jdbc.update("delete from baseline where project_id = ?", id);
        jdbc.update("delete from project where project_id = ?", id);
    }
    void standard(int hours) {
        jdbc.update("insert into company_rate_card_version(id, company_id, version_no, effective_date, hours_per_md, currency, source_sha256, normalized_hash, operation_id, created_by, created_at) values (?, ?, 1, '2026-01-01', ?, 'KRW', ?, ?, ?, ?, now())",
                companyVersion, member.companyId(), hours, "a".repeat(64), "b".repeat(64), companyVersion.toString(), member.companyMemberId());
    }
    void assertReleased() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }
    @Test @DisplayName("실제 기준선·단가표를 읽은 상세 응답 전체가 같다")
    void preservesDetailResponse() {
        assertThat(service.get(id, member)).isEqualTo(expected);
    }
    @Test @DisplayName("단가표의 단위 불일치는 상세 응답의 rateCardIssue로 남는다")
    void preservesRateCardIssue() {
        standard(7);
        var response = service.get(id, member);
        assertThat(response.currentRateCard()).isNull();
        assertThat(response.rateCardIssue().code()).isEqualTo("PROJECT_RATE_CARD_UNIT_MISMATCH");
        assertThat(response.currentBaseline()).isEqualTo(expected.currentBaseline());
        assertThat(response.requestStatus()).isEqualTo(expected.requestStatus());
    }
    @Test @DisplayName("실효 단가표 스냅샷은 쓰기 트랜잭션으로 저장되고 외부 호출 전에 연결을 반환한다")
    void snapshotWritesFinishBeforeGateways() {
        standard(8);
        doAnswer(call -> { assertReleased(); return null; }).when(identity).assertProjectAccess(any(), any());
        when(changes.countChangeRequests(any())).thenAnswer(call -> {
            assertReleased(); return Map.of(id, new ProjectChangeRequestGateway.ChangeRequestCount(2, 5));
        });
        when(identity.getProjectManagers(any())).thenAnswer(call -> { assertReleased(); return Map.of(); });
        var response = service.get(id, member);
        assertThat(response.currentRateCard().rateCardVersionId()).isNotEqualTo(cardId);
        assertThat(jdbc.queryForObject("select count(*) from effective_rate_card_snapshot where project_id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(service.get(id, member).currentRateCard()).isEqualTo(response.currentRateCard());
        assertThat(jdbc.queryForObject("select count(*) from effective_rate_card_snapshot where project_id = ?", Integer.class, id)).isEqualTo(1);
    }
    @Test @DisplayName("없는 프로젝트는 404가 먼저이며 권한이 없으면 후속 호출을 중단한다")
    void preservesNotFoundAndForbiddenOrder() {
        assertThatThrownBy(() -> service.get(UUID.randomUUID(), member)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(identity, changes);
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(identity).assertProjectAccess(member.companyMemberId(), id);
        assertThatThrownBy(() -> service.get(id, member)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(changes);
    }
}
