package com.weave.common.service;

import com.weave.common.dto.CompanyMemberCreateRequest;
import com.weave.common.entity.*;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.*;
import com.weave.global.exception.BusinessException;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CompanyMemberInvitationMailTest {
    final CompanyRepository companies = mock(CompanyRepository.class);
    final CompanyMemberRepository members = mock(CompanyMemberRepository.class);
    final AuditEventService audit = mock(AuditEventService.class);
    final AuthMailService mail = mock(AuthMailService.class);
    final UUID companyId = UUID.randomUUID(), userId = UUID.randomUUID();
    final Company company = mock(Company.class);
    final CompanyMember caller = mock(CompanyMember.class);
    final CompanyMemberService service = new CompanyMemberService(companies, members, audit, mail, "https://weave.example/");
    final CompanyMemberCreateRequest request = new CompanyMemberCreateRequest("Guest", "Guest@example.invalid", "MEMBER", false);

    @BeforeEach void setup() {
        when(companies.findById(companyId)).thenReturn(Optional.of(company));
        when(company.getCompanyId()).thenReturn(companyId);
        when(company.getCompanyName()).thenReturn("테스트 회사");
        when(caller.getCompanyMemberId()).thenReturn(UUID.randomUUID());
        when(caller.getMemberRole()).thenReturn("OWNER");
        when(members.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(companyId, userId, "ACTIVE")).thenReturn(List.of(caller));
        when(members.findAllByCompany_CompanyIdAndMemberEmailIgnoreCase(companyId, "guest@example.invalid")).thenReturn(List.of());
        when(members.save(any(CompanyMember.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test void unregisteredEmailReceivesInvitationWithoutBeingActivated() {
        var response = service.invite(companyId, userId, request);
        assertEquals("INVITED", response.memberStatus());
        assertNull(response.userId());
        assertEquals("MEMBER", response.memberRole());
        var order = inOrder(members, mail);
        order.verify(members).flush();
        order.verify(mail).sendWorkspaceInvitation("guest@example.invalid", "테스트 회사", "MEMBER", "https://weave.example/?invitation=1#/onboarding-invitation");
    }

    @Test void mailFailurePropagatesAsRuntimeErrorForTransactionRollback() {
        doThrow(new BusinessException(CommonErrorCode.MAIL_SEND_FAILED)).when(mail).sendWorkspaceInvitation(any(), any(), any(), any());
        var error = assertThrows(BusinessException.class, () -> service.invite(companyId, userId, request));
        assertEquals(CommonErrorCode.MAIL_SEND_FAILED, error.getErrorCode());
    }

    @Test void duplicateInvitationDoesNotSendMail() {
        when(members.findAllByCompany_CompanyIdAndMemberEmailIgnoreCase(companyId, "guest@example.invalid")).thenReturn(List.of(caller));
        assertThrows(BusinessException.class, () -> service.invite(companyId, userId, request));
        verifyNoInteractions(mail);
        verify(members, never()).save(any());
    }

    @Test void ordinaryMemberCannotInviteOrSendMail() {
        when(caller.getMemberRole()).thenReturn("MEMBER");
        assertThrows(BusinessException.class, () -> service.invite(companyId, userId, request));
        verifyNoInteractions(mail);
    }

    @Test void adminCannotGrantAdminRole() {
        when(caller.getMemberRole()).thenReturn("ADMIN");
        assertThrows(BusinessException.class, () -> service.invite(companyId, userId, new CompanyMemberCreateRequest("Guest", "Guest@example.invalid", "ADMIN", true)));
        verifyNoInteractions(mail);
    }
}
