package com.weave.identity.internal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import com.weave.common.entity.AuthSession;
import com.weave.common.entity.CompanyMember;
import com.weave.common.repository.AuthSessionRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.MemberLookup.LookupStatus;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MemberLookupServiceTest {
    private final AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    private final CompanyMemberRepository members = mock(CompanyMemberRepository.class);
    private final MemberLookupService service = new MemberLookupService(sessions, members);
    private final UUID user = UUID.randomUUID(), sid = UUID.randomUUID(), company = UUID.randomUUID();

    @Test
    @DisplayName("세션이 없으면 멤버 조회 없이 비활성 세션을 반환한다")
    void returnsInactiveWithoutMembershipLookupWhenSessionMissing() {
        when(sessions.findById(sid)).thenReturn(Optional.empty());
        assertEquals(LookupStatus.INACTIVE_SESSION, service.find(user, sid, company).status());
        verifyNoInteractions(members);
    }

    @Test
    @DisplayName("사용자 불일치·취소·만료 세션은 비활성 세션으로 반환한다")
    void rejectsInvalidSessionsBeforeMembershipLookup() {
        AuthSession session = mock(AuthSession.class);
        when(sessions.findById(sid)).thenReturn(Optional.of(session));
        when(session.getUserId()).thenReturn(UUID.randomUUID());
        assertEquals(LookupStatus.INACTIVE_SESSION, service.find(user, sid, company).status());
        verifyNoInteractions(members);
        when(session.getUserId()).thenReturn(user);
        when(session.isActiveAt(any(OffsetDateTime.class))).thenReturn(false);
        assertEquals(LookupStatus.INACTIVE_SESSION, service.find(user, sid, company).status());
        verifyNoInteractions(members);
    }

    @Test
    @DisplayName("활성 구성원이 없거나 역할이 비어 있으면 구성원 아님을 반환한다")
    void returnsNotMemberForMissingOrInvalidMembership() {
        activeSession();
        when(members.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(company, user, "ACTIVE")).thenReturn(List.of());
        assertEquals(LookupStatus.NOT_MEMBER, service.find(user, sid, company).status());
        CompanyMember member = mock(CompanyMember.class);
        when(member.getMemberRole()).thenReturn("  ");
        when(members.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(company, user, "ACTIVE")).thenReturn(List.of(member));
        assertEquals(LookupStatus.NOT_MEMBER, service.find(user, sid, company).status());
    }

    @Test
    @DisplayName("정상 세션과 활성 구성원은 역할과 구성원 ID를 변환한다")
    void returnsActiveMemberWithMappedRoleAndId() {
        activeSession();
        UUID memberId = UUID.randomUUID();
        CompanyMember member = mock(CompanyMember.class);
        when(member.getCompanyMemberId()).thenReturn(memberId);
        when(member.getMemberRole()).thenReturn(" PROJECT_MANAGER ");
        when(members.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(company, user, "ACTIVE")).thenReturn(List.of(member));
        var result = service.find(user, sid, company);
        assertEquals(LookupStatus.ACTIVE_MEMBER, result.status());
        assertEquals(memberId, result.companyMemberId());
        assertEquals(CompanyRole.PM, result.companyRole());
    }

    private void activeSession() {
        AuthSession session = mock(AuthSession.class);
        when(session.getUserId()).thenReturn(user);
        when(session.isActiveAt(any(OffsetDateTime.class))).thenReturn(true);
        when(sessions.findById(sid)).thenReturn(Optional.of(session));
    }
}
