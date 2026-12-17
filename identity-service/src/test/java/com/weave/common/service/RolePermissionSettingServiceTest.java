package com.weave.common.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.weave.common.dto.RolePermissionSettings;
import com.weave.common.dto.RolePermissionSettings.RoleSetting;
import com.weave.common.entity.Company;
import com.weave.common.entity.CompanyMember;
import com.weave.common.entity.CompanyRolePermission;
import com.weave.common.entity.ProjectMember;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.CompanyRolePermissionRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.global.exception.BusinessException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RolePermissionSettingServiceTest {
    private final CompanyMemberRepository members = mock(CompanyMemberRepository.class);
    private final ProjectMemberRepository assignments = mock(ProjectMemberRepository.class);
    private final CompanyRolePermissionRepository settings = mock(CompanyRolePermissionRepository.class);
    private final AuditEventService audit = mock(AuditEventService.class);
    private final RolePermissionSettingService service = new RolePermissionSettingService(members, assignments, settings, audit);
    private final UUID company = UUID.randomUUID(), user = UUID.randomUUID(), actor = UUID.randomUUID(), project = UUID.randomUUID();

    private CompanyMember member(String companyRole, String projectRole) {
        Company owner = mock(Company.class);
        when(owner.getCompanyId()).thenReturn(company);
        CompanyMember member = mock(CompanyMember.class);
        when(member.getCompanyMemberId()).thenReturn(actor);
        when(member.getMemberStatus()).thenReturn("ACTIVE");
        when(member.getMemberRole()).thenReturn(companyRole);
        when(member.getCompany()).thenReturn(owner);
        when(members.findById(actor)).thenReturn(Optional.of(member));
        when(members.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(company, user, "ACTIVE")).thenReturn(List.of(member));
        if (projectRole != null) {
            ProjectMember assignment = mock(ProjectMember.class);
            when(assignment.getProjectRole()).thenReturn(projectRole);
            when(assignments.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(project, actor)).thenReturn(Optional.of(assignment));
        }
        return member;
    }

    private void saved(String role, boolean allowed) {
        CompanyRolePermission row = CompanyRolePermission.create(company, "COST_READ", role);
        row.change(allowed, actor);
        when(settings.findByCompanyIdAndPermissionAndProjectRole(company, "COST_READ", role)).thenReturn(Optional.of(row));
        when(settings.findAllByCompanyIdAndPermission(company, "COST_READ")).thenReturn(List.of(row));
    }

    @Test
    void defaultsAllowOnlyPm() {
        member("MEMBER", "PM");
        assertTrue(service.canReadCost(actor, project));
        member("MEMBER", "DEVELOPER");
        assertFalse(service.canReadCost(actor, project));
    }

    @Test
    void savedSettingOverridesDefault() {
        member("MEMBER", "DEVELOPER");
        saved("DEVELOPER", true);
        assertTrue(service.canReadCost(actor, project));
    }

    @Test
    void companyAdminAlwaysAllowedEvenInReadOnlyRole() {
        member("ADMIN", "VIEWER");
        assertTrue(service.canReadCost(actor, project));
        verify(settings, never()).findByCompanyIdAndPermissionAndProjectRole(any(), any(), any());
    }

    @Test
    void unassignedMemberIsDenied() {
        member("OWNER", null);
        when(assignments.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(project, actor)).thenReturn(Optional.empty());
        assertFalse(service.canReadCost(actor, project));
    }

    @Test
    void getReturnsEveryRoleWithDefaults() {
        member("MEMBER", null);
        RolePermissionSettings result = service.get(company, user, "cost-read");
        assertEquals("COST_READ", result.permission());
        assertEquals(List.of("PM", "APPROVER", "MEMBER", "DEVELOPER", "VIEWER"), result.roles().stream().map(RoleSetting::role).toList());
        assertEquals(List.of(true, false, false, false, false), result.roles().stream().map(RoleSetting::allowed).toList());
    }

    @Test
    void onlyAdminCanUpdateAndChangeIsAudited() {
        member("PM", null);
        var request = new RolePermissionSettings.UpdateRequest(List.of(new RoleSetting("APPROVER", true)));
        assertThrows(BusinessException.class, () -> service.update(company, user, "COST_READ", request));
        verify(settings, never()).save(any());

        member("ADMIN", null);
        RolePermissionSettings result = service.update(company, user, "COST_READ", request);
        assertTrue(result.roles().stream().filter(role -> role.role().equals("APPROVER")).findFirst().orElseThrow().allowed());
        verify(settings).save(any(CompanyRolePermission.class));
        verify(audit).record(eq(user), eq(actor), eq(company), isNull(), eq("ROLE_PERMISSION_UPDATED"), eq("COMPANY"), eq(company), anyMap());
    }

    @Test
    void rejectsUnknownPermissionAndRole() {
        member("ADMIN", null);
        assertThrows(BusinessException.class, () -> service.get(company, user, "SALARY_READ"));
        var request = new RolePermissionSettings.UpdateRequest(List.of(new RoleSetting("OWNER", true)));
        assertThrows(BusinessException.class, () -> service.update(company, user, "COST_READ", request));
    }
}
