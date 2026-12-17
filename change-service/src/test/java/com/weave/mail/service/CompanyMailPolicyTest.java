package com.weave.mail.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.mail.service.CompanyMailPolicy.Mode;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class CompanyMailPolicyTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final ChangeProjectGateway projects = mock(ChangeProjectGateway.class);
    private final ChangeIdentityGateway identity = mock(ChangeIdentityGateway.class);
    private final CompanyMailPolicy policies = new CompanyMailPolicy(db, projects, identity);
    private final UUID company = UUID.randomUUID();
    private final UUID member = UUID.randomUUID();
    private final CurrentMember admin = new CurrentMember(UUID.randomUUID(), company, member, CompanyRole.ADMIN);

    @Test
    void memberAndCrossTenantUpdatesFailBeforeDatabaseAccess() {
        var user = new CurrentMember(UUID.randomUUID(), company, member, CompanyRole.MEMBER);
        assertThatThrownBy(() -> policies.read(user)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.update(user, company, Mode.ALLOW, 0)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.update(admin, UUID.randomUUID(), Mode.ALLOW, 0))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(db);
    }

    @Test
    void unsetPreservesLegacyAndConflictingUpdateFails() {
        assertThat(policies.read(admin).mode()).isEqualTo(Mode.PROJECT);
        assertThatThrownBy(() -> policies.update(admin, company, Mode.ALLOW, 1))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.update(admin, company, Mode.ALLOW, 0))
                .isInstanceOf(BusinessException.class);
        when(db.update(anyString(), eq(company), eq(1L), eq("ALLOW"), eq(member))).thenReturn(1);
        assertThat(policies.update(admin, company, Mode.ALLOW, 0).revision()).isOne();
    }

    @Test
    void twoProjectsInheritAndOtherCompanyIsIsolated() {
        var allowed = new CompanyMailPolicy.Decision(company, Mode.ALLOW, 1);
        when(db.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<CompanyMailPolicy.Decision>>any(),
                eq(company))).thenReturn(java.util.List.of(allowed));
        for (var owner : java.util.List.of(company, company, UUID.randomUUID())) {
            UUID id = UUID.randomUUID();
            when(projects.findMembershipContext(id)).thenReturn(Optional.of(
                    new ChangeProjectGateway.ProjectMembershipContext(id, owner)));
            var decision = policies.resolve(id, member);
            assertThat(decision.companyId()).isEqualTo(owner);
            assertThat(decision.mode()).isEqualTo(owner.equals(company) ? Mode.ALLOW : Mode.PROJECT);
            verify(identity).assertChangeRequestPermission(member, id, ChangeIdentityGateway.ChangeRequestAction.CREATE);
        }
        assertThatThrownBy(() -> policies.resolve(UUID.randomUUID(), member)).isInstanceOf(BusinessException.class);
    }
}
