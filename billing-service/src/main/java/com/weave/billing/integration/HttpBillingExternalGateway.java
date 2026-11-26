package com.weave.billing.integration;

import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.billing.exception.BillingErrorCode;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 합의 조회 두 메서드만 HTTP로 호출한다.
 * 나머지는 연결 전 구현에 위임한다.
 * customerApproved와 internallyApproved는 모놀리스 FacadeBillingExternalGateway와 같은 동작을 유지하기 위해 true로 둔다.
 * 실제 승인 상태 연결은 기획 결정 후 반영한다.
 */
@Component
@Primary
@ConditionalOnExpression("'${app.change.base-url:}'.length() > 0")
public class HttpBillingExternalGateway implements BillingExternalGateway {
    private final RestClient client;
    private final String baseUrl;
    private final NotConnectedBillingExternalGateway fallback = new NotConnectedBillingExternalGateway();

    public HttpBillingExternalGateway(@Value("${app.change.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.change.timeout:3s}") Duration timeout) {
        this.baseUrl = baseUrl;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeout);
        requestFactory.setReadTimeout(timeout);
        this.client = RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader("X-Internal-Token", token)
                .build();
    }

    @Override
    public AgreementItemSnapshot getAgreementItem(UUID agreementItemId) {
        ItemResponse response = get("/internal/v1/agreements/items/" + agreementItemId, ItemResponse.class);
        return new AgreementItemSnapshot(response.agreementItemId(), response.changeAgreementId(), response.projectId(),
                response.agreedAmount(), response.currency(), response.chargeType(), response.completionRequired(),
                response.acceptanceRequired(), true, true);
    }

    @Override
    public UUID getAgreementProjectId(UUID agreementId) {
        return get("/internal/v1/agreements/" + agreementId + "/project", ProjectResponse.class).projectId();
    }

    private <T> T get(String path, Class<T> type) {
        try {
            T body = client.get().uri(URI.create(baseUrl + path)).retrieve()
                    .onStatus(HttpStatusCode::isError, (request, response) -> {
                        if (response.getStatusCode().value() == 404) {
                            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "합의 대상을 찾을 수 없습니다.");
                        }
                        throw new BusinessException(BillingErrorCode.EXTERNAL_NOT_CONNECTED);
                    }).body(type);
            if (body == null) {
                throw new BusinessException(BillingErrorCode.EXTERNAL_NOT_CONNECTED);
            }
            return body;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(BillingErrorCode.EXTERNAL_NOT_CONNECTED);
        }
    }

    @Override
    public void assertProjectAccess(UUID actorId, UUID projectId) {
        fallback.assertProjectAccess(actorId, projectId);
    }

    @Override
    public void assertCanApprove(UUID actorId, UUID projectId) {
        fallback.assertCanApprove(actorId, projectId);
    }

    @Override
    public void assertCanExecute(UUID actorId, UUID projectId) {
        fallback.assertCanExecute(actorId, projectId);
    }

    @Override
    public void assertCanManageInvoice(UUID actorId, UUID projectId) {
        fallback.assertCanManageInvoice(actorId, projectId);
    }

    @Override
    public void assertCanIssueInvoice(UUID actorId, UUID projectId) {
        fallback.assertCanIssueInvoice(actorId, projectId);
    }

    @Override
    public void validateJobRole(UUID projectId, UUID jobRoleId) {
        fallback.validateJobRole(projectId, jobRoleId);
    }

    @Override
    public void validateAcceptanceEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        fallback.validateAcceptanceEvidenceFiles(projectId, fileObjectIds);
    }

    @Override
    public void validateBillingEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        fallback.validateBillingEvidenceFiles(projectId, fileObjectIds);
    }

    @Override
    public void recordAudit(UUID projectId, String targetType, UUID targetId, String action, UUID actorId,
            String reason, Map<String, Object> before, Map<String, Object> after) {
        fallback.recordAudit(projectId, targetType, targetId, action, actorId, reason, before, after);
    }

    public record ItemResponse(UUID agreementItemId, UUID changeAgreementId, UUID projectId, BigDecimal agreedAmount,
            String currency, String chargeType, boolean completionRequired, boolean acceptanceRequired) {
    }

    public record ProjectResponse(UUID projectId) {
    }
}
