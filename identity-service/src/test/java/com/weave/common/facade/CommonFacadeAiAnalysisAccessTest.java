package com.weave.common.facade;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.common.entity.Company;
import com.weave.common.entity.CompanyMember;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.common.service.AuditEventService;
import com.weave.common.integration.ProjectMembershipGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** G-17 AI 분석 조회 인가: 활성 구성원 + (회사 관리자 또는 해당 프로젝트 배정). */
class CommonFacadeAiAnalysisAccessTest {

    private final CompanyMemberRepository companyMembers = mock(CompanyMemberRepository.class);
    private final ProjectMemberRepository projectMembers = mock(ProjectMemberRepository.class);
    private final ProjectMembershipGateway projectFacade = mock(ProjectMembershipGateway.class);
    private final CommonFacade facade = new CommonFacade(companyMembers, projectMembers,
            mock(AuditEventService.class), projectFacade);

    private UUID memberId;
    private UUID companyId;
    private UUID projectId;

    @BeforeEach
    void setUp() {
        memberId = UUID.randomUUID();
        companyId = UUID.randomUUID();
        projectId = UUID.randomUUID();
    }

    @Test
    void activeManagerCanReadAnyProjectAnalysisInCompany() {
        activeMember("ADMIN");
        when(projectFacade.findCompanyId(projectId)).thenReturn(Optional.of(companyId));

        assertDoesNotThrow(() -> facade.assertAiAnalysisReadAccess(memberId, projectId));
    }

    @Test
    void activeProjectMemberCanReadProjectAnalysis() {
        activeMember("MEMBER");
        when(projectFacade.findCompanyId(projectId)).thenReturn(Optional.of(companyId));
        when(projectMembers.existsByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, memberId))
                .thenReturn(true);

        assertDoesNotThrow(() -> facade.assertAiAnalysisReadAccess(memberId, projectId));
    }

    @Test
    void nonProjectMemberCannotReadAndGetsNotFoundToHideExistence() {
        activeMember("MEMBER");
        when(projectFacade.findCompanyId(projectId)).thenReturn(Optional.of(companyId));
        when(projectMembers.existsByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, memberId))
                .thenReturn(false);

        BusinessException e = assertThrows(BusinessException.class,
                () -> facade.assertAiAnalysisReadAccess(memberId, projectId));
        assertEquals(GlobalErrorCode.NOT_FOUND, e.getErrorCode());
    }

    @Test
    void sameProjectMemberFlagFromAnotherCompanyStillDenied() {
        activeMember("MEMBER");
        when(projectFacade.findCompanyId(projectId)).thenReturn(Optional.of(UUID.randomUUID()));
        when(projectMembers.existsByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, memberId))
                .thenReturn(true);

        BusinessException e = assertThrows(BusinessException.class,
                () -> facade.assertAiAnalysisReadAccess(memberId, projectId));
        assertEquals(GlobalErrorCode.NOT_FOUND, e.getErrorCode());
    }

    @Test
    void unknownProjectIsDenied() {
        activeMember("MEMBER");
        when(projectFacade.findCompanyId(projectId)).thenReturn(Optional.empty());

        assertThrows(BusinessException.class, () -> facade.assertAiAnalysisReadAccess(memberId, projectId));
    }

    @Test
    void inactiveMemberIsForbidden() {
        CompanyMember member = member("INACTIVE");
        when(companyMembers.findById(member.getCompanyMemberId())).thenReturn(Optional.of(member));

        BusinessException e = assertThrows(BusinessException.class,
                () -> facade.assertAiAnalysisReadAccess(member.getCompanyMemberId(), projectId));
        assertEquals(GlobalErrorCode.FORBIDDEN, e.getErrorCode());
    }

    private void activeMember(String role) {
        CompanyMember member = member("ACTIVE");
        when(member.getMemberRole()).thenReturn(role);
        when(companyMembers.findById(memberId)).thenReturn(Optional.of(member));
    }

    private CompanyMember member(String status) {
        Company company = mock(Company.class);
        when(company.getCompanyId()).thenReturn(companyId);
        CompanyMember member = mock(CompanyMember.class);
        when(member.getCompanyMemberId()).thenReturn(memberId);
        when(member.getCompany()).thenReturn(company);
        when(member.getMemberStatus()).thenReturn(status);
        return member;
    }
}
