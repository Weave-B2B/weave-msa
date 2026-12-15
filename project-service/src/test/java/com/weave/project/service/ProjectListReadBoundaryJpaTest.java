package com.weave.project.service;

import com.weave.global.auth.*;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = "spring.datasource.hikari.pool-name=project-list-boundary-test")
@ContextConfiguration(classes = ProjectServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(ProjectListService.class)
// DataJpaTest의 기본 트랜잭션을 꺼 서비스가 연결을 반환하는 실제 시점을 확인한다.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@DirtiesContext
@Isolated
class ProjectListReadBoundaryJpaTest {
    @Autowired ProjectListService service;
    @Autowired ProjectRepository projects;
    @Autowired BaselineRepository baselines;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired HikariDataSource pool;
    @MockitoBean ProjectIdentityGateway identity;
    @MockitoBean ProjectChangeRequestGateway changes;
    @MockitoBean ProjectBillingGateway billing;
    @MockitoBean ProjectAttentionGateway attention;
    CurrentMember member;
    UUID id, baselineId;
    final OffsetDateTime viewed = OffsetDateTime.parse("2026-12-01T00:00:00Z");
    final LocalDate start = LocalDate.of(2026, 1, 1), end = LocalDate.of(2026, 12, 31);
    final ProjectListQuery query = new ProjectListQuery(null, null, null, null, null);

    @BeforeEach void seed() {
        member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var p = Project.create(member.companyId(), "고객", "프로젝트", ContractType.FIXED_PRICE,
                    start, end, "KRW", member.companyMemberId());
            p.changeDisplayInfo(new BigDecimal("1000"), "개발사");
            projects.saveAndFlush(p); id = p.getProjectId();
            baselineId = baselines.saveAndFlush(Baseline.createActive(p, 2, start, "기준", member.companyMemberId())).getBaselineId();
            jdbc.update("insert into project_member_preference(project_preference_id, project_id, company_member_id, favorite, last_viewed_at) values (?, ?, ?, true, ?)",
                    UUID.randomUUID(), id, member.companyMemberId(), viewed);
        });
        when(identity.getProjectIdsOf(member.companyMemberId())).thenReturn(Set.of(id));
        when(identity.getProjectManagers(List.of(id))).thenReturn(Map.of(id,
                List.of(new ProjectIdentityGateway.MemberSummary(member.companyMemberId(), "담당자", "pm@example.test"))));
        when(changes.countChangeRequests(List.of(id))).thenReturn(Map.of(id, new ProjectChangeRequestGateway.ChangeRequestCount(2, 5)));
        when(attention.read(List.of(id), member)).thenReturn(List.of());
        clearInvocations(identity, changes, attention);
    }
    @AfterEach void cleanup() {
        jdbc.update("delete from project_member_preference where project_id = ?", id);
        jdbc.update("delete from baseline where project_id = ?", id);
        jdbc.update("delete from project where project_id = ?", id);
    }
    void assertReleased() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }
    void assertGatewayOrder() {
        var order = inOrder(identity, attention, changes);
        order.verify(identity).getProjectIdsOf(member.companyMemberId());
        order.verify(attention).read(List.of(id), member);
        order.verify(changes).countChangeRequests(List.of(id));
        order.verify(identity).getProjectManagers(List.of(id));
        order.verifyNoMoreInteractions();
    }
    @Test @DisplayName("프로젝트 목록의 항목·페이지·기준선·즐겨찾기와 호출 순서를 유지한다")
    void preservesListResponseAndOrder() {
        var response = service.list(member, query, 0, 1);
        var item = new ProjectListResponse.Item(id, "프로젝트", "고객", "개발사", "담당자", new BigDecimal("1000.00"),
                "KRW", start, end, null, 5, 0L, ProjectDetailResponse.CumulativeImpact.notConnected(),
                ProjectStatus.PREPARING, ProjectIdentityGateway.ProjectRole.PM, ContractType.FIXED_PRICE, 2,
                new ProjectDetailResponse.CurrentBaseline(baselineId, 2, start), true, viewed);
        assertThat(response).isEqualTo(new ProjectListResponse(new ProjectListResponse.TabCounts(1, 0, 1, 0L, 1),
                List.of(item), 0, 1, 1, 1, ProjectHomeAttention.from(List.of())));
        assertGatewayOrder();
    }
    @Test @DisplayName("プロ젝트 내보내기의 CSV 내용과 호출 순서를 유지한다")
    void preservesExportAndOrder() {
        assertThat(new String(service.export(member, query), StandardCharsets.UTF_8)).isEqualTo(
                "프로젝트명,고객사,회사의 역할,담당 PM,계약 금액,통화,시작일,종료일,변경 요청 수,상태\r\n"
                        + "프로젝트,고객,개발사,담당자,1000.00,KRW,2026-01-01,2026-12-31,5,준비 중\r\n");
        assertGatewayOrder();
    }
    @ParameterizedTest
    @CsvSource({"false,attention", "false,counts", "false,managers", "true,attention", "true,counts", "true,managers"})
    @DisplayName("목록·내보내기의 identity·change 호출마다 트랜잭션과 Hikari 활성 연결이 없다")
    void gatewaysHoldNoConnections(boolean export, String gateway) {
        when(identity.getProjectIdsOf(member.companyMemberId())).thenAnswer(call -> { assertReleased(); return Set.of(id); });
        if (gateway.equals("attention")) {
            when(attention.read(List.of(id), member)).thenAnswer(call -> { assertReleased(); return List.of(); });
        } else if (gateway.equals("counts")) {
            when(changes.countChangeRequests(List.of(id))).thenAnswer(call -> {
                assertReleased(); return Map.of(id, new ProjectChangeRequestGateway.ChangeRequestCount(2, 5));
            });
        } else {
            when(identity.getProjectManagers(List.of(id))).thenAnswer(call -> { assertReleased(); return Map.of(); });
        }
        if (export) service.export(member, query);
        else service.list(member, query, 0, 1);
        assertReleased();
        assertGatewayOrder();
    }
}
