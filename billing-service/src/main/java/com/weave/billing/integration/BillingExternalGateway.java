package com.weave.billing.integration;
import com.weave.billing.dto.AgreementItemSnapshot;
import java.util.UUID;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
public interface BillingExternalGateway {
    AgreementItemSnapshot getAgreementItem(UUID agreementItemId);
    UUID getAgreementProjectId(UUID agreementId);
    void assertProjectAccess(UUID actorId, UUID projectId);
    void assertCanApprove(UUID actorId, UUID projectId);
    void assertCanExecute(UUID actorId, UUID projectId);
    void validateInvoicePermission(UUID actorId, UUID projectId);
    void assertCanManageInvoice(UUID actorId, UUID projectId);
    void assertCanIssueInvoice(UUID actorId, UUID projectId);
    void validateJobRole(UUID projectId, UUID jobRoleId);
    void validateAcceptanceEvidenceFiles(UUID projectId, java.util.Collection<UUID> fileObjectIds);
    void validateBillingEvidenceFiles(UUID projectId, java.util.Collection<UUID> fileObjectIds);
    void recordAudit(UUID projectId, String targetType, UUID targetId, String action,
            UUID actorId, String reason, Map<String, Object> before, Map<String, Object> after);
    FinancialContext financialContext(UUID projectId);
    Optional<FinancialBasis> financialBasis(UUID projectId);
    List<FinalizedAmount> listFinalizedAmounts(UUID projectId);
    List<FinalizedBudgetItem> finalizedBudgetItems(UUID projectId);
    RequestItemContext getRequestItemContext(UUID requestItemId);
    EstimateSummary getEstimateSummary(UUID reviewVersionId, UUID actorId);

    record FinancialContext(BigDecimal contractAmount, String currency) {}
    record FinancialBasis(int revision, java.time.LocalDate asOf, BigDecimal contractRevenue, BigDecimal expectedDirectCost, List<UUID> includedAgreementIds) {}
    record FinalizedAmount(UUID agreementId, BigDecimal amount, String currency, OffsetDateTime finalizedAt) {}
    record FinalizedBudgetItem(UUID agreementId, UUID requestItemId, BigDecimal amount, String currency, String decision) {}
    record RequestItemContext(UUID requestItemId, UUID changeRequestId, UUID projectId, UUID reviewVersionId) {}
    record EstimateSummary(String currency, List<EstimateLine> lines) {}
    record EstimateLine(List<UUID> itemIds, BigDecimal internalAmount) {}
}
