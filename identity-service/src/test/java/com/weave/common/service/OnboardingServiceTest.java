package com.weave.common.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.common.dto.GoogleLoginResponse;
import com.weave.common.dto.InvitationResponse;
import com.weave.common.dto.WorkspaceCreateRequest;
import com.weave.common.entity.AppUser;
import com.weave.common.entity.Company;
import com.weave.common.entity.CompanyMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.CompanyRepository;
import com.weave.global.exception.BusinessException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OnboardingServiceTest {

    private final AppUserRepository appUserRepository = mock(AppUserRepository.class);
    private final CompanyRepository companyRepository = mock(CompanyRepository.class);
    private final CompanyMemberRepository companyMemberRepository = mock(CompanyMemberRepository.class);
    private final AuditEventService auditEventService = mock(AuditEventService.class);
    private final OnboardingService service =
            new OnboardingService(appUserRepository, companyRepository, companyMemberRepository, auditEventService);

    private final UUID userId = UUID.randomUUID();
    private final AppUser user = mock(AppUser.class);

    @BeforeEach
    void setUp() {
        when(user.getUserId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("Me@Weave.dev");
        when(user.getUserName()).thenReturn("이석현");
        when(appUserRepository.findById(userId)).thenReturn(Optional.of(user));
        when(appUserRepository.findForCredentialUpdate(userId)).thenReturn(Optional.of(user));
        when(companyRepository.save(any(Company.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(companyMemberRepository.save(any(CompanyMember.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createsTheWorkspaceWithTheCreatorAsActiveOwner() {
        GoogleLoginResponse.CompanyMembershipInfo created =
                service.createWorkspace(userId, new WorkspaceCreateRequest(" 픽셀웍스 ", "고객사 프로젝트 관리"));

        assertEquals("픽셀웍스", created.companyName());
        assertEquals("OWNER", created.memberRole());
        assertEquals("ACTIVE", created.memberStatus());
        assertTrue(created.canApprove());
        assertEquals("me@weave.dev", created.memberEmail());
        assertEquals("이석현", created.memberName());
    }

    @Test
    void listsOnlyInvitationsNotLinkedToAnotherUser() {
        Company company = Company.create("픽셀웍스", null);
        CompanyMember mine = CompanyMember.newInvitation(company, "이석현", "me@weave.dev", "MEMBER", false, null);
        CompanyMember someoneElses = CompanyMember.newInvitation(company, "다른 사람", "me@weave.dev", "PM", false, null);
        AppUser other = mock(AppUser.class);
        when(other.getUserId()).thenReturn(UUID.randomUUID());
        someoneElses.linkUser(other);
        when(companyMemberRepository.findAllByMemberEmailIgnoreCaseAndMemberStatusIgnoreCase("Me@Weave.dev", "INVITED"))
                .thenReturn(List.of(mine, someoneElses));

        List<InvitationResponse> invitations = service.listMyInvitations(userId);

        assertEquals(1, invitations.size());
        assertEquals("MEMBER", invitations.get(0).memberRole());
    }

    @Test
    void acceptingAnInvitationLinksTheUserAndActivatesTheMember() {
        Company company = Company.create("픽셀웍스", null);
        UUID invitationId = UUID.randomUUID();
        CompanyMember invitation = CompanyMember.newInvitation(company, "me", "me@weave.dev", "ADMIN", true, null);
        UUID companyId = UUID.randomUUID();
        org.springframework.test.util.ReflectionTestUtils.setField(company, "companyId", companyId);
        when(companyMemberRepository.findCompanyIdByMemberId(invitationId)).thenReturn(Optional.of(companyId));
        when(companyRepository.findForMembershipChange(companyId)).thenReturn(Optional.of(company));
        when(companyMemberRepository.findByCompanyMemberId(invitationId)).thenReturn(Optional.of(invitation));

        GoogleLoginResponse.CompanyMembershipInfo joined = service.acceptInvitation(userId, invitationId);

        assertEquals("ACTIVE", joined.memberStatus());
        assertEquals("이석현", joined.memberName());
        assertEquals("ADMIN", joined.memberRole());
        assertEquals(user, invitation.getUser());
    }

    @Test
    void cannotAcceptAnInvitationSentToAnotherEmail() {
        Company company = Company.create("픽셀웍스", null);
        UUID invitationId = UUID.randomUUID();
        CompanyMember invitation = CompanyMember.newInvitation(company, "남", "other@weave.dev", "MEMBER", false, null);
        UUID companyId = UUID.randomUUID();
        org.springframework.test.util.ReflectionTestUtils.setField(company, "companyId", companyId);
        when(companyMemberRepository.findCompanyIdByMemberId(invitationId)).thenReturn(Optional.of(companyId));
        when(companyRepository.findForMembershipChange(companyId)).thenReturn(Optional.of(company));
        when(companyMemberRepository.findByCompanyMemberId(invitationId)).thenReturn(Optional.of(invitation));

        BusinessException error = assertThrows(BusinessException.class, () -> service.acceptInvitation(userId, invitationId));
        assertEquals(CommonErrorCode.INVITATION_NOT_FOUND, error.getErrorCode());
    }
}
