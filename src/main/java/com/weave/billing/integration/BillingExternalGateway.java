package com.weave.billing.integration;
import com.weave.billing.dto.AgreementItemSnapshot;
import java.util.UUID;
public interface BillingExternalGateway {
    AgreementItemSnapshot getAgreementItem(UUID agreementItemId);
    void assertProjectAccess(UUID actorId, UUID projectId);
    void assertCanApprove(UUID actorId, UUID projectId);
    void validateJobRole(UUID projectId, UUID jobRoleId);
    void validateEvidenceFile(UUID projectId, UUID fileObjectId);
}
