package com.weave.project.integration;

import com.weave.global.internalapi.InternalApiClient;
import com.weave.project.exception.ProjectErrorCode;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${app.change.base-url:}'.length() > 0")
public class HttpProjectChangeRequestGateway implements ProjectChangeRequestGateway {
    private final InternalApiClient client;
    public HttpProjectChangeRequestGateway(@Value("${app.change.base-url}") String url, @Value("${app.internal.service-token:}") String token, @Value("${app.change.timeout:3s}") Duration timeout) { client = new InternalApiClient(url, token, timeout, ProjectErrorCode.EXTERNAL_NOT_CONNECTED); }
    public Map<UUID, ChangeRequestCount> countChangeRequests(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        return client.post("/internal/v1/change-requests/counts", Map.of("projectIds", ids), new ParameterizedTypeReference<Map<UUID,ChangeRequestCount>>() {});
    }
    public long countReanalysisTargets(UUID baselineId) { return client.get("/internal/v1/change-requests/reanalysis-targets/count?baselineId={baselineId}", CountResponse.class, baselineId).count(); }
    public void notifyBaselineChanged(BaselineChangeNotice notice) {
        client.post("/internal/v1/change-requests/baseline-changed", notice, Map.class);
    }
    public Set<UUID> baselinesUsedAsEvidence(Collection<UUID> ids) {
        if (ids.isEmpty()) return Set.of();
        return client.post("/internal/v1/change-requests/baseline-evidence-usage", Map.of("baselineIds", ids), UsedBaselines.class).usedBaselineIds();
    }
    record CountResponse(long count) {}
    record UsedBaselines(Set<UUID> usedBaselineIds) {}
}
