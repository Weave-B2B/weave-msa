package com.weave.common.facade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.weave.common.dto.AuditRecord;
import com.weave.common.dto.MemberSummary;
import com.weave.common.dto.ProjectRole;
import com.weave.common.entity.Company;
import com.weave.common.entity.CompanyMember;
import com.weave.common.entity.ProjectMember;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.common.service.AuditEventService;
import com.weave.common.integration.ProjectMembershipGateway;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CommonFacadeTest {
    private CompanyMemberRepository companyMembers;
    private ProjectMemberRepository projectMembers;
    private AuditEventService auditEvents;
    private ProjectMembershipGateway membershipGateway;
    private CommonFacade facade;

    @BeforeEach
    void setUp() {
        companyMembers = mock(CompanyMemberRepository.class);
        projectMembers = mock(ProjectMemberRepository.class);
        auditEvents = mock(AuditEventService.class);
        membershipGateway = mock(ProjectMembershipGateway.class);
        facade = new CommonFacade(companyMembers, projectMembers, auditEvents, membershipGateway);
    }

    @Test
    void projectRoleIgnoresRemovedMembershipAndMapsProjectManagerToPm() {
        UUID projectId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        ProjectMember membership = mock(ProjectMember.class);
        when(membership.getProjectRole()).thenReturn("PROJECT_MANAGER");
        when(projectMembers.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, memberId))
                .thenReturn(Optional.of(membership));

        assertEquals(ProjectRole.PM, facade.getProjectRole(projectId, memberId).orElseThrow());
    }

    @Test
    void memberSummariesIncludeInactiveMembersForHistoricalDisplay() {
        UUID id = UUID.randomUUID();
        CompanyMember formerMember = member(UUID.randomUUID(), id, "INACTIVE");
        when(companyMembers.findAllById(List.of(id))).thenReturn(List.of(formerMember));

        Map<UUID, MemberSummary> result = facade.getMemberSummaries(List.of(id));

        assertEquals("Ada", result.get(id).memberName());
        assertEquals("ada@example.com", result.get(id).memberEmail());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("승인 가능 멤버는 프로젝트 소속·미제거·활성 상태만 반환한다")
    void approversFilterProjectMembershipAndMemberState() {
        UUID projectId = UUID.randomUUID();
        CompanyMember approver = member(UUID.randomUUID(), UUID.randomUUID(), "ACTIVE");
        when(approver.getCanApprove()).thenReturn(true);
        CompanyMember inactive = member(UUID.randomUUID(), UUID.randomUUID(), "INACTIVE");
        ProjectMember first = mock(ProjectMember.class);
        ProjectMember second = mock(ProjectMember.class);
        ProjectMember notApprover = mock(ProjectMember.class);
        when(first.getCompanyMember()).thenReturn(approver);
        when(second.getCompanyMember()).thenReturn(inactive);
        CompanyMember nonApprover = member(UUID.randomUUID(), UUID.randomUUID(), "ACTIVE");
        when(nonApprover.getCanApprove()).thenReturn(false);
        when(notApprover.getCompanyMember()).thenReturn(nonApprover);
        when(projectMembers.findAllByProjectIdAndRemovedAtIsNull(projectId)).thenReturn(List.of(first, second, notApprover));

        assertEquals(List.of(approver.getCompanyMemberId()), facade.getApprovers(projectId).stream()
                .map(MemberSummary::companyMemberId).toList());
    }

    @Test
    void recordsStructuredAuditAtTheProvidedBusinessTime() {
        UUID companyId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        CompanyMember actor = member(companyId, memberId, "ACTIVE");
        when(companyMembers.findById(memberId)).thenReturn(Optional.of(actor));
        AuditRecord record = new AuditRecord(companyId, UUID.randomUUID(), "PROJECT", targetId, "UPDATE", memberId,
                Map.of("status", "DRAFT"), Map.of("status", "ACTIVE"), "approved", null);

        facade.recordAudit(record);

        verify(auditEvents).record(isNull(), eq(memberId), eq(companyId), eq(record.projectId()), eq("UPDATE"),
                eq("PROJECT"), eq(targetId), argThat(details -> details.get("before").equals(record.before())
                        && details.get("after").equals(record.after()) && "approved".equals(details.get("reason"))), isNull());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("프로젝트 생성 멤버 등록은 프로젝트 회사 재조회를 하지 않는다")
    void addProjectMemberForNewProjectTrustsCompanyIdAndIsIdempotent() {
        UUID companyId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        CompanyMember target = member(companyId, memberId, "ACTIVE");
        CompanyMember actor = member(companyId, actorId, "ACTIVE");
        ProjectMember active = mock(ProjectMember.class);
        UUID existingId = UUID.randomUUID();
        when(active.getProjectMemberId()).thenReturn(existingId);
        when(companyMembers.findByCompanyMemberIdAndCompany_CompanyId(memberId, companyId)).thenReturn(Optional.of(target));
        when(companyMembers.findById(actorId)).thenReturn(Optional.of(actor));
        when(projectMembers.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, memberId)).thenReturn(Optional.of(active));

        assertEquals(existingId, facade.addProjectMemberForNewProject(companyId, projectId, memberId, ProjectRole.PM, actorId));

        verifyNoInteractions(membershipGateway);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("일반 멤버 등록에서 projectId가 null이면 프로젝트 조회를 하지 않고 400을 반환한다")
    void addProjectMemberWithNullProjectIdRejectsBeforeLookup() {
        org.junit.jupiter.api.Assertions.assertThrows(
                com.weave.global.exception.BusinessException.class,
                () -> facade.addProjectMember(UUID.randomUUID(), null, UUID.randomUUID(), ProjectRole.PM, UUID.randomUUID()));
        verifyNoInteractions(membershipGateway);
    }

    private CompanyMember member(UUID companyId, UUID memberId, String status) {
        Company company = mock(Company.class);
        CompanyMember member = mock(CompanyMember.class);
        when(company.getCompanyId()).thenReturn(companyId);
        when(member.getCompany()).thenReturn(company);
        when(member.getCompanyMemberId()).thenReturn(memberId);
        when(member.getMemberName()).thenReturn("Ada");
        when(member.getMemberEmail()).thenReturn("ada@example.com");
        when(member.getMemberStatus()).thenReturn(status);
        return member;
    }
}
