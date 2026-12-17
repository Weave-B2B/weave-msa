package com.weave.mail.service;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CompanyMailPolicy {
    public enum Mode { PROJECT, ALLOW, BLOCK }
    public record Decision(UUID companyId, Mode mode, long revision) {}

    private final JdbcTemplate jdbc;
    private final ChangeProjectGateway projects;
    private final ChangeIdentityGateway identity;

    private Decision latest(UUID companyId) {
        return jdbc.query("""
                SELECT mode, revision FROM company_mail_ai_policy
                WHERE company_id = ? ORDER BY revision DESC LIMIT 1
                """, (rs, row) -> new Decision(companyId, Mode.valueOf(rs.getString(1)), rs.getLong(2)),
                companyId).stream().findFirst().orElse(new Decision(companyId, Mode.PROJECT, 0));
    }

    private void authorize(CurrentMember actor) {
        if (actor == null || actor.companyId() == null || actor.companyMemberId() == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (!actor.hasAnyRole(CompanyRole.ADMIN, CompanyRole.COMPANY_ADMIN, CompanyRole.OWNER)) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        }
    }

    public Decision read(CurrentMember actor) {
        authorize(actor);
        return latest(actor.companyId());
    }

    @Transactional
    public Decision update(CurrentMember actor, UUID expectedCompany, Mode mode, long revision) {
        authorize(actor);
        if (!actor.companyId().equals(expectedCompany)) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        }
        if (mode == null || mode == Mode.PROJECT || revision < 0) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        if (latest(actor.companyId()).revision() != revision || jdbc.update("""
                INSERT INTO company_mail_ai_policy(company_id, revision, mode, changed_by)
                VALUES (?, ?, ?, ?) ON CONFLICT (company_id, revision) DO NOTHING
                """, actor.companyId(), revision + 1, mode.name(), actor.companyMemberId()) != 1) {
            throw new BusinessException(GlobalErrorCode.CONFLICT);
        }
        return new Decision(actor.companyId(), mode, revision + 1);
    }

    public Decision resolve(UUID projectId, UUID memberId) {
        identity.assertChangeRequestPermission(memberId, projectId,
                ChangeIdentityGateway.ChangeRequestAction.CREATE);
        var context = projects.findMembershipContext(projectId)
                .filter(c -> projectId.equals(c.projectId()) && c.companyId() != null)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.FORBIDDEN));
        return latest(context.companyId());
    }
}
