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
    public void assertProjectNotReadOnly(UUID actor, UUID project) { throw unavailable(); }
    public void assertProjectAccess(UUID actor, UUID project) { throw unavailable(); }
    public void assertAiAnalysisReadAccess(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanApprove(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanReadCost(UUID actor, UUID project) { throw unavailable(); }
    public void assertChangeRequestPermission(UUID actor, UUID project, ChangeRequestAction action) { throw unavailable(); }
    public void validateAssignee(UUID project, UUID assignee) { throw unavailable(); }
    public void recordAudit(AuditRecord record) { throw unavailable(); }
    public java.util.List<MemberSummary> getApprovers(UUID projectId) { throw unavailable(); }
    public java.util.Set<UUID> getProjectIdsOf(UUID memberId) { throw unavailable(); }
    @Override
    public java.time.OffsetDateTime getMemberJoinedAt(UUID memberId) { throw unavailable(); }
}
