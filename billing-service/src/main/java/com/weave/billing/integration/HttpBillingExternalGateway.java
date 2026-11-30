package com.weave.billing.integration;

import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.billing.exception.BillingErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * 합의 조회 두 메서드만 HTTP로 호출한다.
 * 나머지는 연결 전 구현에 위임한다.
 * customerApproved와 internallyApproved는 모놀리스 FacadeBillingExternalGateway와 같은 동작을 유지하기 위해 true로 둔다.
 * 실제 승인 상태 연결은 기획 결정 후 반영한다.
 */
@Component
@ConditionalOnExpression("'${app.change.base-url:}'.length() > 0 || '${app.identity.base-url:}'.length() > 0 || '${app.project.base-url:}'.length() > 0")
public class HttpBillingExternalGateway implements BillingExternalGateway {
    private final InternalApiClient changeClient;
    private final InternalApiClient identityClient;
    private final InternalApiClient projectClient;
    private final NotConnectedBillingExternalGateway fallback = new NotConnectedBillingExternalGateway();

    @Autowired
    public HttpBillingExternalGateway(@Value("${app.change.base-url:}") String baseUrl,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.change.timeout:3s}") Duration changeTimeout,
            @Value("${app.identity.base-url:}") String identityBaseUrl,
            @Value("${app.identity.timeout:3s}") Duration identityTimeout,
            @Value("${app.project.base-url:}") String projectBaseUrl,
            @Value("${app.project.timeout:3s}") Duration projectTimeout) {
        this.changeClient = new InternalApiClient(baseUrl, token, changeTimeout, BillingErrorCode.EXTERNAL_NOT_CONNECTED);
        this.identityClient = new InternalApiClient(identityBaseUrl, token, identityTimeout, BillingErrorCode.EXTERNAL_NOT_CONNECTED);
        this.projectClient = new InternalApiClient(projectBaseUrl, token, projectTimeout, BillingErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    /** 기존 합의 전용 단위 테스트와 수동 조립 호출을 위한 호환 생성자다. */
    public HttpBillingExternalGateway(String changeUrl, String token, Duration timeout) {
        this(changeUrl, token, timeout, "", timeout, "", timeout);
    }

    @Override
    public AgreementItemSnapshot getAgreementItem(UUID agreementItemId) {
        ItemResponse response = changeClient.get("/internal/v1/agreements/items/{agreementItemId}", ItemResponse.class,
                agreementItemId);
        return new AgreementItemSnapshot(response.agreementItemId(), response.changeAgreementId(), response.projectId(),
                response.agreedAmount(), response.currency(), response.chargeType(), response.completionRequired(),
                response.acceptanceRequired(), true, true);
    }

    @Override
    public UUID getAgreementProjectId(UUID agreementId) {
        return changeClient.get("/internal/v1/agreements/{agreementId}/project", ProjectResponse.class, agreementId).projectId();
    }
    @Override public FinancialContext financialContext(UUID projectId) { return projectClient.get("/internal/v1/projects/{projectId}/financial-context", FinancialContext.class, projectId); }
    @Override public Optional<FinancialBasis> financialBasis(UUID projectId) { return projectClient.getOptional("/internal/v1/projects/{projectId}/financial-basis", FinancialBasis.class, projectId); }
    @Override public List<FinalizedAmount> listFinalizedAmounts(UUID projectId) { return changeClient.get("/internal/v1/agreements/finalized-amounts?projectId={projectId}", new org.springframework.core.ParameterizedTypeReference<List<FinalizedAmount>>() {}, projectId); }
    @Override public List<FinalizedBudgetItem> finalizedBudgetItems(UUID projectId) { return changeClient.get("/internal/v1/agreements/finalized-budget-items?projectId={projectId}", new org.springframework.core.ParameterizedTypeReference<List<FinalizedBudgetItem>>() {}, projectId); }
    @Override public RequestItemContext getRequestItemContext(UUID requestItemId) { return changeClient.get("/internal/v1/change-requests/request-items/{requestItemId}/context", RequestItemContext.class, requestItemId); }
    @Override public EstimateSummary getEstimateSummary(UUID reviewVersionId, UUID actorId) { return changeClient.getWithHeader("/internal/v1/estimates/review-versions/{reviewVersionId}/summary", EstimateSummary.class, "X-Actor-Member-Id", actorId, reviewVersionId); }

    @Override
    public void assertProjectAccess(UUID actorId, UUID projectId) {
        permission(actorId, projectId, "ACCESS");
    }

    @Override
    public void assertCanApprove(UUID actorId, UUID projectId) {
        permission(actorId, projectId, "APPROVE");
    }

    @Override
    public void assertCanExecute(UUID actorId, UUID projectId) {
        permission(actorId, projectId, "MANAGE");
    }
    @Override public void validateInvoicePermission(UUID actorId, UUID projectId) { permission(actorId, projectId, "MANAGE"); }

    @Override
    public void assertCanManageInvoice(UUID actorId, UUID projectId) {
        permission(actorId, projectId, "MANAGE");
    }

    @Override
    public void assertCanIssueInvoice(UUID actorId, UUID projectId) {
        permission(actorId, projectId, "APPROVE");
    }

    @Override
    public void validateJobRole(UUID projectId, UUID jobRoleId) {
        projectClient.postNoContent("/internal/v1/projects/{projectId}/job-roles/{jobRoleId}/validate", Map.of(), projectId, jobRoleId);
    }

    @Override
    public void validateAcceptanceEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        projectClient.postNoContent("/internal/v1/projects/{projectId}/acceptance-evidence/validate", Map.of("ids", fileObjectIds), projectId);
    }

    @Override
    public void validateBillingEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        projectClient.postNoContent("/internal/v1/projects/{projectId}/billing-evidence/validate", Map.of("ids", fileObjectIds), projectId);
    }

    @Override
    public void recordAudit(UUID projectId, String targetType, UUID targetId, String action, UUID actorId,
            String reason, Map<String, Object> before, Map<String, Object> after) {
        var membership = projectClient.getOptional("/internal/v1/projects/{projectId}/membership", Membership.class, projectId)
                .orElseThrow(() -> new com.weave.global.exception.BusinessException(com.weave.global.exception.GlobalErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
        identityClient.postNoContent("/internal/v1/auth/audits", new AuditBody(membership.companyId(), projectId, targetType, targetId, action, actorId, before, after, reason, java.time.OffsetDateTime.now()));
    }

    private void permission(UUID actorId, UUID projectId, String permission) {
        identityClient.postNoContent("/internal/v1/auth/project-permissions/check", Map.of("companyMemberId", actorId, "projectId", projectId, "permission", permission));
    }

    public record ItemResponse(UUID agreementItemId, UUID changeAgreementId, UUID projectId, BigDecimal agreedAmount,
            String currency, String chargeType, boolean completionRequired, boolean acceptanceRequired) {
    }

    public record ProjectResponse(UUID projectId) {
    }
    public record Membership(UUID projectId, UUID companyId) {}
    public record AuditBody(UUID companyId, UUID projectId, String targetType, UUID targetId, String action, UUID changedBy,
            Map<String,Object> before, Map<String,Object> after, String reason, java.time.OffsetDateTime occurredAt) {}
}
