package com.weave.project.service;

import com.weave.project.integration.ProjectChangeRequestGateway.ChangeRequestCount;
import com.weave.project.integration.ProjectBillingGateway;
import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.project.integration.ProjectIdentityGateway.MemberSummary;
import com.weave.project.integration.ProjectIdentityGateway.ProjectRole;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.ProjectListQuery;
import com.weave.project.dto.ProjectListResponse;
import com.weave.project.dto.ProjectListSummaryResponse;
import com.weave.project.dto.ProjectListTab;
import com.weave.project.dto.ProjectScope;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.ProjectStatus;
import com.weave.project.repository.ProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProjectListServiceTest {

    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final ProjectIdentityGateway commonFacade = mock(ProjectIdentityGateway.class);
    private final ProjectChangeRequestGateway changeRequestFacade = mock(ProjectChangeRequestGateway.class);
    private final ProjectBillingGateway billingGateway = mock(ProjectBillingGateway.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ProjectIdentityGateway> provider = mock(ObjectProvider.class);
    private final UUID companyId = UUID.randomUUID();
    private final CurrentMember me = new CurrentMember(UUID.randomUUID(), companyId, UUID.randomUUID(), CompanyRole.PM);
    private final com.weave.project.repository.ProjectMemberPreferenceRepository preferences = mock(com.weave.project.repository.ProjectMemberPreferenceRepository.class);
    private final com.weave.project.integration.ProjectAttentionGateway attention = mock(com.weave.project.integration.ProjectAttentionGateway.class);
    private ProjectListService service;
    private Project mono;
    private Project route;
    private Project done;

    @BeforeEach
    void setUp() {
        when(provider.getObject()).thenReturn(commonFacade);
        service = new ProjectListService(projectRepository, org.mockito.Mockito.mock(com.weave.project.repository.BaselineRepository.class), provider, changeRequestFacade, billingGateway,
                preferences, attention, com.weave.testing.ReadTransactionTestSupport.manager());
        when(billingGateway.getProjectUnbilledSummaries(any())).thenReturn(Map.of());
        mono = project("모노마켓 커머스 구축", "모노마켓", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 27),
                ProjectStatus.IN_PROGRESS);
        mono.changeDisplayInfo(new BigDecimal("120000000"), "SI 업체");
        route = project("루트픽 구축", "루비콘", LocalDate.of(2026, 12, 1), LocalDate.of(2027, 2, 1),
                ProjectStatus.PREPARING);
        done = project("오브리빙, \"리뉴얼\"", "오브젝트", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1),
                ProjectStatus.COMPLETED);
        ReflectionTestUtils.setField(mono, "createdAt", java.time.OffsetDateTime.parse("2026-12-03T00:00:00Z"));
        ReflectionTestUtils.setField(route, "createdAt", java.time.OffsetDateTime.parse("2026-12-02T00:00:00Z"));
        ReflectionTestUtils.setField(done, "createdAt", java.time.OffsetDateTime.parse("2026-12-01T00:00:00Z"));
        when(projectRepository.findByCompanyIdOrderByCreatedAtDesc(companyId)).thenReturn(List.of(mono, route, done));
        when(commonFacade.getProjectIdsOf(me.companyMemberId())).thenReturn(Set.of(mono.getProjectId(), done.getProjectId()));
        when(commonFacade.getProjectManagers(anyCollection())).thenReturn(Map.of(
                mono.getProjectId(), List.of(new MemberSummary(me.companyMemberId(), "이석현", "me@weave.dev")),
                route.getProjectId(), List.of(new MemberSummary(UUID.randomUUID(), "박PM", "pm@weave.dev"))));
        when(changeRequestFacade.countChangeRequests(any())).thenReturn(Map.of(
                mono.getProjectId(), new ChangeRequestCount(2, 5),
                route.getProjectId(), new ChangeRequestCount(1, 1)));
    }

    @Test
    void 탭_건수는_탭과_상관없이_세고_목록은_탭으로_거른다() {
        ProjectListResponse response = service.list(me,
                new ProjectListQuery(ProjectScope.ALL, ProjectListTab.IN_PROGRESS, null, null, null), 0, 20);

        assertEquals(new ProjectListResponse.TabCounts(2, 1, 3), response.tabCounts());
        assertEquals(2, response.totalElements());
        ProjectListResponse.Item first = response.content().get(0);
        assertEquals("이석현", first.pmName());
        assertEquals(5, first.changeRequestCount());
        assertEquals(ProjectRole.PM, first.myProjectRole());
        ProjectListResponse.Item second = response.content().get(1);
        assertEquals("박PM", second.pmName());
        assertNull(second.myProjectRole());
        assertNull(second.needsReviewCount());
    }

    @Test
    void 내_프로젝트_고객사_기간_검색으로_거른다() {
        assertEquals(2, service.list(me, new ProjectListQuery(ProjectScope.MINE, null, null, null, null), 0, 20)
                .totalElements());
        assertEquals(1, service.list(me, new ProjectListQuery(null, null, "루비콘", null, null), 0, 20)
                .totalElements());
        assertEquals(List.of(mono.getProjectId()), service.list(me,
                new ProjectListQuery(null, null, null, YearMonth.of(2026, 11), null), 0, 20)
                .content().stream().map(ProjectListResponse.Item::projectId).toList());
        assertEquals(1, service.list(me, new ProjectListQuery(null, null, null, null, "모노"), 0, 20)
                .totalElements());
    }

    @Test
    void 요약_카드의_처리_중은_B의_진행_중_변경요청으로_세고_나머지는_연결_전이라_null() {
        ProjectListSummaryResponse summary = service.summary(me, ProjectScope.ALL);

        assertEquals(new ProjectListSummaryResponse.InProgress(3L, 2L), summary.inProgress());
        assertNull(summary.needsReview().count());
        assertNull(summary.negotiating().count());
        assertTrue(summary.unbilled().isEmpty());
    }

    @Test
    void 내보내기는_BOM_CSV이고_쉼표와_따옴표를_감싼다() {
        String csv = new String(service.export(me, new ProjectListQuery(null, ProjectListTab.COMPLETED, null, null, null)),
                StandardCharsets.UTF_8);

        assertTrue(csv.startsWith("프로젝트명,"));
        assertTrue(csv.contains("\"오브리빙, \"\"리뉴얼\"\"\",오브젝트"));
        assertEquals(2, csv.split("\r\n").length);
    }

    @Test
    void favoritesAndContractFilterApplyBeforePagination() {
        var favorite = preference(route, true, null);
        when(preferences.findAllByCompanyMemberIdAndProject_ProjectIdIn(any(), any())).thenReturn(List.of(favorite));
        var query = new ProjectListQuery(null, ProjectListTab.FAVORITES, null, null, null,
                ContractType.FIXED_PRICE, null);
        var response = service.list(me, query, 0, 1);
        assertEquals(1, response.totalElements());
        assertEquals(route.getProjectId(), response.content().get(0).projectId());
        assertTrue(response.content().get(0).favorite());
        assertEquals(1, response.tabCounts().favorites());
    }

    @Test
    void deadlineSortAndRecentViewSortUseWholeResultAndPutMissingDatesLast() {
        ReflectionTestUtils.setField(route, "endDate", null);
        var oldView = preference(mono, false, java.time.OffsetDateTime.parse("2026-12-01T00:00:00Z"));
        var recentView = preference(route, false, java.time.OffsetDateTime.parse("2026-12-04T00:00:00Z"));
        when(preferences.findAllByCompanyMemberIdAndProject_ProjectIdIn(any(), any())).thenReturn(List.of(oldView, recentView));
        var recent = service.list(me, new ProjectListQuery(null, null, null, null, null), 0, 1);
        assertEquals(route.getProjectId(), recent.content().get(0).projectId());
        var deadline = service.list(me, new ProjectListQuery(null, null, null, null, null, null,
                com.weave.project.dto.ProjectListSort.DEADLINE_ASC), 2, 1);
        assertEquals(route.getProjectId(), deadline.content().get(0).projectId());
    }

    @Test
    void attentionCountsRequestsNotItemsAndFiltersProjectsBeforePagination() {
        var request = new com.weave.project.dto.ProjectHomeAttention.Request(mono.getProjectId(), UUID.randomUUID(), "검토", true, true, true);
        when(attention.read(any(), any())).thenReturn(List.of(request));
        var response = service.list(me, new ProjectListQuery(null, ProjectListTab.NEEDS_REVIEW, null, null, null), 0, 1);
        assertEquals(1, response.totalElements());
        assertEquals(mono.getProjectId(), response.content().get(0).projectId());
        assertEquals(1L, response.content().get(0).needsReviewCount());
        assertEquals(1L, response.attention().needsReviewProjects());
        assertEquals(1L, response.attention().assignedReviewRequests());
        assertEquals(1L, response.attention().reanalysisRequests());
        verify(attention).read(List.of(mono.getProjectId(), done.getProjectId()), me);
    }

    @Test
    void unavailableReviewDataIsNotPresentedAsZeroOrAFalseEmptyTab() {
        when(attention.read(any(), any())).thenThrow(new com.weave.global.exception.BusinessException(
                com.weave.global.exception.GlobalErrorCode.SERVICE_UNAVAILABLE));
        var all = service.list(me, new ProjectListQuery(null, null, null, null, null), 0, 20);
        assertEquals(3, all.totalElements());
        assertNull(all.attention().needsReviewProjects());
        assertNull(all.content().get(0).needsReviewCount());
        org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
                () -> service.list(me, new ProjectListQuery(null, ProjectListTab.NEEDS_REVIEW, null, null, null), 0, 20));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    @org.junit.jupiter.api.DisplayName("목록·내보내기는 DB 조회를 읽기 트랜잭션에서 끝내고 외부 호출을 실행한다")
    void readsBeforeGatewaysInReadOnlyTransactions(boolean export) {
        when(projectRepository.findByCompanyIdOrderByCreatedAtDesc(companyId)).thenAnswer(call -> {
            org.assertj.core.api.Assertions.assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            org.assertj.core.api.Assertions.assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            return List.of(mono, route, done);
        });
        when(preferences.findAllByCompanyMemberIdAndProject_ProjectIdIn(any(), any())).thenAnswer(call -> {
            org.assertj.core.api.Assertions.assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return List.of(preference(mono, true, null));
        });
        when(changeRequestFacade.countChangeRequests(any())).thenAnswer(call -> {
            org.assertj.core.api.Assertions.assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return Map.of();
        });
        if (export) service.export(me, new ProjectListQuery(null, null, null, null, null));
        else service.list(me, new ProjectListQuery(null, null, null, null, null), 0, 20);
        var order = org.mockito.Mockito.inOrder(commonFacade, projectRepository, preferences, attention, changeRequestFacade);
        order.verify(commonFacade).getProjectIdsOf(me.companyMemberId());
        order.verify(projectRepository).findByCompanyIdOrderByCreatedAtDesc(companyId);
        order.verify(preferences).findAllByCompanyMemberIdAndProject_ProjectIdIn(any(), any());
        order.verify(attention).read(any(), any());
        order.verify(changeRequestFacade).countChangeRequests(any());
        order.verify(commonFacade).getProjectManagers(any());
    }

    private com.weave.project.entity.ProjectMemberPreference preference(Project project, boolean favorite,
            java.time.OffsetDateTime viewedAt) {
        var result = mock(com.weave.project.entity.ProjectMemberPreference.class);
        when(result.getProjectId()).thenReturn(project.getProjectId());
        when(result.isFavorite()).thenReturn(favorite);
        when(result.getLastViewedAt()).thenReturn(viewedAt);
        return result;
    }

    private Project project(String name, String customer, LocalDate start, LocalDate end, ProjectStatus status) {
        Project project = Project.create(companyId, customer, name, ContractType.FIXED_PRICE, start, end, "KRW",
                me.companyMemberId());
        ReflectionTestUtils.setField(project, "projectId", UUID.randomUUID());
        project.changeStatus(status);
        return project;
    }
}
