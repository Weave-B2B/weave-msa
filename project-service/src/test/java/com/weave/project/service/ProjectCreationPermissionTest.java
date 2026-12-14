package com.weave.project.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.ProjectCreateRequest;
import com.weave.project.entity.Project;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.project.integration.ProjectIdentityGateway.ProjectRole;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.ProjectRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

class ProjectCreationPermissionTest {
    final ProjectRepository projects = mock(ProjectRepository.class);
    final ProjectIdentityGateway identity = mock(ProjectIdentityGateway.class);
    @SuppressWarnings("unchecked")
    final ObjectProvider<ProjectIdentityGateway> provider = mock(ObjectProvider.class);
    final ProjectAccessChecker access = new ProjectAccessChecker(projects, provider);
    final ProjectService service = new ProjectService(projects, mock(BaselineRepository.class),
            mock(ProjectFacade.class), access, identity, mock(ProjectChangeRequestGateway.class), com.weave.testing.ReadTransactionTestSupport.manager());

    ProjectCreateRequest request(UUID manager) {
        return new ProjectCreateRequest("권한 검증 프로젝트", "가상 고객", null, null, null,
                null, null, null, manager, null);
    }
    void savedProject(UUID id) {
        when(projects.save(any())).thenAnswer(call -> {
            Project project = call.getArgument(0);
            ReflectionTestUtils.setField(project, "projectId", id);
            return project;
        });
    }
    @ParameterizedTest @EnumSource(CompanyRole.class)
    void activeCompanyMemberCanCreateAndBecomesProjectManager(CompanyRole role) {
        var member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), role);
        UUID projectId = UUID.randomUUID(); savedProject(projectId);
        assertThat(service.create(member, request(null)).projectId()).isEqualTo(projectId);
        verify(identity).addProjectMember(member.companyId(), projectId, member.companyMemberId(), ProjectRole.PM, member.companyMemberId());
        verify(identity, times(1)).addProjectMember(any(), any(), any(), any(), any());
    }
    @Test void selectingAnotherManagerNeverLocksTheCreatorOut() {
        var member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);
        UUID projectId = UUID.randomUUID(), managerId = UUID.randomUUID(); savedProject(projectId);
        service.create(member, request(managerId));
        verify(identity).addProjectMember(member.companyId(), projectId, managerId, ProjectRole.PM, member.companyMemberId());
        verify(identity).addProjectMember(member.companyId(), projectId, member.companyMemberId(), ProjectRole.PM, member.companyMemberId());
    }
    @Test void invalidPeriodDoesNotCreateProjectOrGrantMembership() {
        var member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);
        var invalid = new ProjectCreateRequest("프로젝트", "고객", null, java.time.LocalDate.of(2026,12,15),
                java.time.LocalDate.of(2026,12,14), null, null, null, null, null);
        assertThatThrownBy(() -> service.create(member, invalid)).isInstanceOf(com.weave.global.exception.BusinessException.class);
        verifyNoInteractions(projects, identity);
    }
}
