package com.weave.project.service;

import com.weave.global.auth.*;
import com.weave.global.exception.*;
import com.weave.project.dto.*;
import com.weave.project.entity.*;
import com.weave.project.entity.enums.*;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.integration.*;
import com.weave.project.repository.*;
import com.weave.testing.ReadTransactionTestSupport;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectDetailTransactionTest {
    final ProjectRepository projects = mock(ProjectRepository.class);
    final BaselineRepository baselines = mock(BaselineRepository.class);
    final ProjectFacade facade = mock(ProjectFacade.class);
    final ProjectIdentityGateway identity = mock(ProjectIdentityGateway.class);
    final ProjectChangeRequestGateway changes = mock(ProjectChangeRequestGateway.class);
    final CurrentMember member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);
    final Project project = Project.create(member.companyId(), "고객", "프로젝트", ContractType.FIXED_PRICE,
            LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "KRW", member.companyMemberId());
    final UUID id = UUID.randomUUID();
    final org.springframework.transaction.PlatformTransactionManager manager = ReadTransactionTestSupport.manager();
    final ProjectService service;
    @SuppressWarnings("unchecked")
    ProjectDetailTransactionTest() {
        org.springframework.test.util.ReflectionTestUtils.setField(project, "projectId", id);
        ObjectProvider<ProjectIdentityGateway> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(identity);
        service = ReadTransactionTestSupport.proxy(new ProjectService(projects, baselines, facade,
                new ProjectAccessChecker(projects, provider), identity, changes, manager), manager);
        when(projects.findByProjectIdAndCompanyId(id, member.companyId())).thenReturn(Optional.of(project));
    }
    @Test @DisplayName("기준선·단가표·담당자·요청 현황을 포함한 상세 응답 전체를 유지한다")
    void preservesEntireDetailResponse() {
        var baseline = Baseline.createActive(project, 2, LocalDate.of(2026, 1, 1), "기준", member.companyMemberId());
        var card = new RateCardResponse(UUID.randomUUID(), 3, LocalDate.of(2026, 1, 1), BigDecimal.valueOf(8), "KRW", List.of(), null, member.companyMemberId());
        when(baselines.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.of(baseline));
        when(facade.findCurrentRateCard(id)).thenReturn(Optional.of(card));
        when(changes.countChangeRequests(List.of(id))).thenReturn(Map.of(id, new ProjectChangeRequestGateway.ChangeRequestCount(4, 7, 3L)));
        var expected = ProjectDetailResponse.of(project, List.of(), baseline, card, ProjectDetailResponse.CumulativeImpact.notConnected(),
                new ProjectDetailResponse.RequestStatus(null, null, null, 4, 7, 3L, 1L),
                new ProjectDetailResponse.Summary(7, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO), null);
        assertThat(service.get(id, member)).isEqualTo(expected);
        var order = inOrder(projects, identity, baselines, facade, changes);
        order.verify(projects).findByProjectIdAndCompanyId(id, member.companyId());
        order.verify(identity).assertProjectAccess(member.companyMemberId(), id);
        order.verify(baselines).findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE);
        order.verify(facade).findCurrentRateCard(id);
        order.verify(changes).countChangeRequests(List.of(id));
        order.verify(identity).getProjectManagers(List.of(id));
    }
    @Test @DisplayName("프로젝트가 없으면 권한 확인보다 먼저 404를 반환한다")
    void missingProjectPrecedesPermissionCheck() {
        when(projects.findByProjectIdAndCompanyId(id, member.companyId())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(id, member)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(identity, baselines, facade, changes);
    }
    @Test @DisplayName("권한 실패 뒤에는 기준선·단가표·건수를 조회하지 않는다")
    void deniedAccessStopsFurtherQueries() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(identity).assertProjectAccess(member.companyMemberId(), id);
        assertThatThrownBy(() -> service.get(id, member)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(baselines, facade, changes);
    }
    @Test @DisplayName("상세 조회의 모든 외부 호출은 트랜잭션 밖이다")
    void gatewaysRunOutsideTransaction() {
        doAnswer(call -> { assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse(); return null; })
                .when(identity).assertProjectAccess(member.companyMemberId(), id);
        when(changes.countChangeRequests(any())).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse(); return Map.of();
        });
        when(identity.getProjectManagers(any())).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse(); return Map.of();
        });
        service.get(id, member);
    }
}
