package com.weave.change.integration;

import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedChangeIdentityGateway implements ChangeIdentityGateway {
    private BusinessException unavailable() { return new BusinessException(ChangeRequestErrorCode.EXTERNAL_NOT_CONNECTED); }
    public void assertProjectAccess(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanApprove(UUID actor, UUID project) { throw unavailable(); }
    public void assertChangeRequestPermission(UUID actor, UUID project, ChangeRequestAction action) { throw unavailable(); }
    public void validateAssignee(UUID project, UUID assignee) { throw unavailable(); }
    public void recordAudit(AuditRecord record) { throw unavailable(); }
}
