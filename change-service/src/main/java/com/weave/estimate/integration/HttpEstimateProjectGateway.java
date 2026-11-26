package com.weave.estimate.integration;

import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/** 프로젝트 서비스의 견적 요금·역할·워크북 내부 API를 견적 처리에 제공한다. */
@Component
@ConditionalOnExpression("'${app.project.base-url:}'.length() > 0")
public class HttpEstimateProjectGateway implements EstimateProjectGateway {
    private final InternalApiClient client;

    public HttpEstimateProjectGateway(@Value("${app.project.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.project.timeout:3s}") Duration timeout) {
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout,
                EstimateErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    @Override
    public Optional<RateCardSnapshot> findRateCardById(UUID projectId, UUID rateCardId) {
        return client.getOptional("/internal/v1/projects/{projectId}/rate-cards/{rateCardId}",
                RateCardSnapshot.class, projectId, rateCardId);
    }

    @Override
    public Optional<RateCardSnapshot> findCurrentRateCard(UUID projectId) {
        return client.getOptional("/internal/v1/projects/{projectId}/rate-cards/current",
                RateCardSnapshot.class, projectId);
    }

    @Override
    public Optional<RateCardSnapshot> findRateCardByRoleRateId(UUID roleRateId) {
        return client.getOptional("/internal/v1/projects/rate-cards/by-role-rate/{roleRateId}",
                RateCardSnapshot.class, roleRateId);
    }

    @Override
    public List<JobRoleView> getJobRolesByProject(UUID projectId) {
        return client.get("/internal/v1/projects/{projectId}/job-roles",
                new ParameterizedTypeReference<>() {
                }, projectId);
    }

    @Override
    public void assertImpactWorkbookCurrent(UUID projectId, UUID documentVersionId, String sha256) {
        client.postNoContent("/internal/v1/projects/{projectId}/impact-workbook/assert-current",
                new Workbook(documentVersionId, sha256), projectId);
    }

    private record Workbook(UUID documentVersionId, String sha256) {
    }
}
