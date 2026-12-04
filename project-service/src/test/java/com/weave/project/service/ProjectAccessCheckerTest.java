package com.weave.project.service;

import com.weave.project.integration.ProjectIdentityGateway.ProjectRole;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.entity.Project;
import com.weave.project.repository.ProjectRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 문서·기준선 최종 화면의 기준선 변경 권한 (#125, 정책 4) */
class ProjectAccessCheckerTest {

    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final ProjectIdentityGateway commonFacade = mock(ProjectIdentityGateway.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ProjectIdentityGateway> provider = mock(ObjectProvider.class);
    private final ProjectAccessChecker checker = new ProjectAccessChecker(projectRepository, provider);
    private final UUID projectId = UUID.randomUUID();
    private final UUID companyId = UUID.randomUUID();
    private final Project project = mock(Project.class);

    private CurrentMember member(CompanyRole role) {
        CurrentMember member = new CurrentMember(UUID.randomUUID(), companyId, UUID.randomUUID(), role);
        when(provider.getObject()).thenReturn(commonFacade);
        when(projectRepository.findForUpdate(projectId, companyId)).thenReturn(Optional.of(project));
        when(project.getProjectId()).thenReturn(projectId);
        return member;
    }

    @Test
    void 회사_관리자는_프로젝트_멤버이면_PM이_아니어도_판단_근거를_바꿀_수_있다() {
        CurrentMember admin = member(CompanyRole.ADMIN);

        assertSame(project, checker.getProjectForBaselineChange(projectId, admin, true));
        verify(commonFacade).assertProjectAccess(admin.companyMemberId(), projectId);
        verify(commonFacade, never()).getProjectRole(projectId, admin.companyMemberId());
    }

    @Test
    void 프로젝트에_배정되지_않은_회사_관리자는_기준선과_문서_검토를_바꿀_수_없다() {
        CurrentMember admin = member(CompanyRole.ADMIN);
        when(projectRepository.findByProjectIdAndCompanyId(projectId, companyId)).thenReturn(Optional.of(project));
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(commonFacade).assertProjectAccess(admin.companyMemberId(), projectId);

        assertThrows(BusinessException.class, () -> checker.getProjectForBaselineChange(projectId, admin, true));
        assertThrows(BusinessException.class, () -> checker.getProjectForDocumentReview(projectId, admin, true));
    }

    @Test
    void 프로젝트_PM은_판단_근거를_바꿀_수_있다() {
        CurrentMember pm = member(CompanyRole.MEMBER);
        when(commonFacade.getProjectRole(projectId, pm.companyMemberId())).thenReturn(Optional.of(ProjectRole.PM));

        assertSame(project, checker.getProjectForBaselineChange(projectId, pm, true));
    }

    @Test
    void 프로젝트_멤버는_판단_근거를_바꿀_수_없다() {
        CurrentMember member = member(CompanyRole.MEMBER);
        when(commonFacade.getProjectRole(projectId, member.companyMemberId())).thenReturn(Optional.of(ProjectRole.MEMBER));

        BusinessException error = assertThrows(BusinessException.class,
                () -> checker.getProjectForBaselineChange(projectId, member, true));
        assertEquals(GlobalErrorCode.FORBIDDEN, error.getErrorCode());
    }

    @Test
    void 프로젝트_멤버는_참고용_추가를_할_수_있고_외부인은_못_한다() {
        CurrentMember member = member(CompanyRole.MEMBER);
        assertSame(project, checker.getProjectForBaselineChange(projectId, member, false));
        verify(commonFacade).assertProjectAccess(member.companyMemberId(), projectId);

        CurrentMember outsider = member(CompanyRole.MEMBER);
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(commonFacade).assertProjectAccess(outsider.companyMemberId(), projectId);
        assertThrows(BusinessException.class, () -> checker.getProjectForBaselineChange(projectId, outsider, false));
    }
    @Test
    void rateChangesAllowOnlyAdminOrTheProjectsPm() {
        CurrentMember admin = member(CompanyRole.ADMIN);
        assertSame(project, checker.getProjectForRateChange(projectId, admin));
        CurrentMember pm = member(CompanyRole.MEMBER);
        when(commonFacade.getProjectRole(projectId, pm.companyMemberId())).thenReturn(Optional.of(ProjectRole.PM));
        assertSame(project, checker.getProjectForRateChange(projectId, pm));
        CurrentMember outsider = member(CompanyRole.PM);
        when(commonFacade.getProjectRole(projectId, outsider.companyMemberId())).thenReturn(Optional.empty());
        assertEquals(GlobalErrorCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> checker.getProjectForRateChange(projectId, outsider)).getErrorCode());
    }

}
