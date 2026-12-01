package com.weave.run.integration;

import com.weave.global.internalapi.InternalApiClient;
import com.weave.run.exception.RunErrorCode;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** 프로젝트 서비스의 실행용 요금·워크북 내부 API를 실행 처리에 제공한다. */
@Component
@ConditionalOnExpression("'${app.project.base-url:}'.length() > 0")
public class HttpRunProjectGateway implements RunProjectGateway {
    private final InternalApiClient client;

    public HttpRunProjectGateway(@Value("${app.project.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.project.timeout:3s}") Duration timeout) {
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout, RunErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    @Override
    public Optional<RateCardView> findRateCardById(UUID projectId, UUID rateCardId) {
        return client.getOptional("/internal/v1/projects/{projectId}/rate-cards/{rateCardId}",
                RateCardView.class, projectId, rateCardId);
    }

    @Override
    public Optional<RateCardView> findCurrentRateCard(UUID projectId) {
        return client.getOptional("/internal/v1/projects/{projectId}/rate-cards/current",
                RateCardView.class, projectId);
    }
    @Override public UUID getCurrentBaselineId(UUID projectId) {
        return client.get("/internal/v1/projects/{projectId}/baseline/current", CurrentBaseline.class, projectId).baselineId();
    }
    @Override public BaselineSummary getBaselineSummary(UUID baselineId) {
        return client.get("/internal/v1/projects/baselines/{baselineId}/summary", BaselineSummary.class, baselineId);
    }

    @Override
    public Optional<WorkbookReference> findCurrentImpactWorkbook(UUID projectId) {
        return client.getOptional("/internal/v1/projects/{projectId}/impact-workbook/current",
                WorkbookReference.class, projectId);
    }

    @Override
    public void assertImpactWorkbookCurrent(UUID projectId, UUID documentVersionId, String sha256) {
        client.postNoContent("/internal/v1/projects/{projectId}/impact-workbook/assert-current",
                new Workbook(documentVersionId, sha256), projectId);
    }

    private record Workbook(UUID documentVersionId, String sha256) {
    }
    private record CurrentBaseline(UUID baselineId) {}
}
