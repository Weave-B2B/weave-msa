package com.weave.billing.integration;

import com.weave.agreement.facade.AgreementFacade;
import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.common.facade.CommonFacade;
import com.weave.common.dto.AuditRecord;
import java.time.OffsetDateTime;
import java.util.Map;
import com.weave.project.facade.ProjectFacade;
import java.util.Collection;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 통합 백엔드용 어댑터. 향후 MSA 전환 시 이 구현만 API 클라이언트로 교체한다. */
@Component
@RequiredArgsConstructor
public class FacadeBillingExternalGateway implements BillingExternalGateway {

    private final AgreementFacade agreementFacade;
    private final CommonFacade commonFacade;
    private final ProjectFacade projectFacade;

    @Override
    public AgreementItemSnapshot getAgreementItem(UUID agreementItemId) {
        var item = agreementFacade.getAgreementItem(agreementItemId);
        return new AgreementItemSnapshot(item.agreementItemId(), item.changeAgreementId(),
                item.projectId(), item.agreedAmount(), item.currency(), item.chargeType().name(),
                item.completionRequired(), item.acceptanceRequired(), true, true);
    }

    @Override
    public UUID getAgreementProjectId(UUID agreementId) {
        return agreementFacade.getAgreement(agreementId).projectId();
    }

    @Override
    public void assertProjectAccess(UUID actorId, UUID projectId) {
        commonFacade.assertProjectAccess(actorId, projectId);
    }

    @Override
    public void assertCanApprove(UUID actorId, UUID projectId) {
        commonFacade.validateAcceptancePermission(actorId, projectId);
    }

    @Override
    public void assertCanExecute(UUID actorId, UUID projectId) {
        commonFacade.validateExecutionPermission(actorId, projectId);
    }

    @Override
    public void assertCanManageInvoice(UUID actorId, UUID projectId) {
        commonFacade.validateInvoicePermission(actorId, projectId);
    }

    @Override
    public void assertCanIssueInvoice(UUID actorId, UUID projectId) {
        commonFacade.validateInvoiceIssuePermission(actorId, projectId);
    }

    @Override
    public void validateJobRole(UUID projectId, UUID jobRoleId) {
        projectFacade.validateActualEffortJobRole(projectId, jobRoleId);
    }

    @Override
    public void validateAcceptanceEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        projectFacade.validateAcceptanceEvidenceFiles(projectId, fileObjectIds);
    }

    @Override
    public void validateBillingEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        projectFacade.validateBillingEvidenceFiles(projectId, fileObjectIds);
    }

    @Override
    public void recordAudit(UUID projectId, String targetType, UUID targetId, String action,
            UUID actorId, String reason, Map<String, Object> before, Map<String, Object> after) {
        var project = projectFacade.getProjectBillingInfo(projectId);
        commonFacade.recordAudit(new AuditRecord(project.companyId(), projectId, targetType, targetId,
                action, actorId, before, after, reason, OffsetDateTime.now()));
    }
}
