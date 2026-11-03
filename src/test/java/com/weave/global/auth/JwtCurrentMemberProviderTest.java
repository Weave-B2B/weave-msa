package com.weave.global.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.common.entity.CompanyMember;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class JwtCurrentMemberProviderTest {

    private final CompanyMemberRepository companyMemberRepository = mock(CompanyMemberRepository.class);
    private final JwtCurrentMemberProvider provider = new JwtCurrentMemberProvider(companyMemberRepository);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void resolvesOnlyTheActiveMembershipOfTheJwtUserInTheSelectedCompany() {
        UUID userId = UUID.randomUUID();
        UUID companyId = UUID.randomUUID();
        UUID companyMemberId = UUID.randomUUID();
        authenticate(userId);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(JwtCurrentMemberProvider.COMPANY_ID_HEADER, companyId.toString());
        // These headers must have no effect on member identity or role.
        request.addHeader("X-Dev-Member-Id", UUID.randomUUID().toString());
        request.addHeader("X-Dev-Member-Role", "ADMIN");
        CompanyMember member = mock(CompanyMember.class);
        when(member.getCompanyMemberId()).thenReturn(companyMemberId);
        when(member.getMemberRole()).thenReturn("PM");
        when(companyMemberRepository.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(
                companyId, userId, "ACTIVE")).thenReturn(List.of(member));

        CurrentMember currentMember = provider.resolve(request).orElseThrow();

        assertEquals(userId, currentMember.userId());
        assertEquals(companyId, currentMember.companyId());
        assertEquals(companyMemberId, currentMember.companyMemberId());
        assertEquals(CompanyRole.PM, currentMember.memberRole());
        verify(companyMemberRepository).findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(
                companyId, userId, "ACTIVE");
    }

    @Test
    void rejectsACompanyNotActivelyLinkedToTheJwtUser() {
        UUID userId = UUID.randomUUID();
        UUID companyId = UUID.randomUUID();
        authenticate(userId);
        MockHttpServletRequest request = requestFor(companyId);
        when(companyMemberRepository.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(
                companyId, userId, "ACTIVE")).thenReturn(List.of());

        BusinessException exception = assertThrows(BusinessException.class, () -> provider.resolve(request));

        assertEquals(GlobalErrorCode.FORBIDDEN, exception.getErrorCode());
    }

    @Test
    void requiresAnExplicitCompanySelectionForUsersWithSeveralCompanies() {
        authenticate(UUID.randomUUID());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> provider.resolve(new MockHttpServletRequest()));

        assertEquals(GlobalErrorCode.INVALID_INPUT, exception.getErrorCode());
    }

    @Test
    void returnsEmptyWhenNoJwtAuthenticationExists() {
        assertFalse(provider.resolve(requestFor(UUID.randomUUID())).isPresent());
    }

    @Test
    void mapsGovernanceRolesToTheCompanyRolesUsedByBusinessParts() {
        assertEquals(CompanyRole.ADMIN, resolveRole("OWNER"));
        assertEquals(CompanyRole.ADMIN, resolveRole("COMPANY_ADMIN"));
        assertEquals(CompanyRole.ADMIN, resolveRole("ADMIN"));
        assertEquals(CompanyRole.PM, resolveRole("PM"));
        assertEquals(CompanyRole.MEMBER, resolveRole("APPROVER"));
        assertEquals(CompanyRole.MEMBER, resolveRole("MEMBER"));
    }

    private CompanyRole resolveRole(String memberRole) {
        UUID userId = UUID.randomUUID();
        UUID companyId = UUID.randomUUID();
        authenticate(userId);
        CompanyMember member = mock(CompanyMember.class);
        when(member.getCompanyMemberId()).thenReturn(UUID.randomUUID());
        when(member.getMemberRole()).thenReturn(memberRole);
        when(companyMemberRepository.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(
                companyId, userId, "ACTIVE")).thenReturn(List.of(member));
        return provider.resolve(requestFor(companyId)).orElseThrow().memberRole();
    }

    private MockHttpServletRequest requestFor(UUID companyId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(JwtCurrentMemberProvider.COMPANY_ID_HEADER, companyId.toString());
        return request;
    }

    private void authenticate(UUID userId) {
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject(userId.toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(jwt, "N/A", List.of()));
    }
}
