package com.weave.billing.integration;
import com.weave.billing.dto.AgreementItemSnapshot;
import java.util.UUID;
public interface BillingExternalGateway {
    AgreementItemSnapshot getAgreementItem(UUID agreementItemId);
    void assertProjectAccess(UUID actorId, UUID projectId);
    void assertCanApprove(UUID actorId, UUID projectId);
    void validateJobRole(UUID projectId, UUID jobRoleId);
    void validateAcceptanceEvidenceFiles(UUID projectId, java.util.Collection<UUID> fileObjectIds);
    void validateBillingEvidenceFiles(UUID projectId, java.util.Collection<UUID> fileObjectIds);
}
