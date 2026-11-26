package com.weave.integration.change;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.common.facade.CommonFacade;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Primary;

@Component
@Primary
@RequiredArgsConstructor
public class FacadeChangeIdentityGateway implements ChangeIdentityGateway {
    private final CommonFacade common;

    public void assertProjectAccess(UUID actor, UUID project) { common.assertProjectAccess(actor, project); }
    public void assertCanApprove(UUID actor, UUID project) { common.assertCanApprove(actor, project); }
    public void validateAssignee(UUID project, UUID actor) { common.validateAssignee(project, actor); }

    public void assertChangeRequestPermission(UUID actor, UUID project, ChangeRequestAction action) {
        common.assertChangeRequestPermission(actor, project,
                com.weave.common.dto.ChangeRequestAction.valueOf(action.name()));
    }

    public void recordAudit(AuditRecord record) {
        common.recordAudit(new com.weave.common.dto.AuditRecord(record.companyId(), record.projectId(),
                record.targetType(), record.targetId(), record.action(), record.changedBy(), record.before(),
                record.after(), record.reason(), record.occurredAt()));
    }
}
