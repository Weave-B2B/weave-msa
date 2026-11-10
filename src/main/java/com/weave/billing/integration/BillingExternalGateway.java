package com.weave.billing.integration;
import com.weave.billing.dto.AgreementItemSnapshot;
import java.util.UUID;
import java.util.Map;
public interface BillingExternalGateway {
    AgreementItemSnapshot getAgreementItem(UUID agreementItemId);
    UUID getAgreementProjectId(UUID agreementId);
    void assertProjectAccess(UUID actorId, UUID projectId);
    void assertCanApprove(UUID actorId, UUID projectId);
    void assertCanExecute(UUID actorId, UUID projectId);
    void assertCanManageInvoice(UUID actorId, UUID projectId);
    void assertCanIssueInvoice(UUID actorId, UUID projectId);
    void validateJobRole(UUID projectId, UUID jobRoleId);
    void validateAcceptanceEvidenceFiles(UUID projectId, java.util.Collection<UUID> fileObjectIds);
    void validateBillingEvidenceFiles(UUID projectId, java.util.Collection<UUID> fileObjectIds);
    void recordAudit(UUID projectId, String targetType, UUID targetId, String action,
            UUID actorId, String reason, Map<String, Object> before, Map<String, Object> after);
}
