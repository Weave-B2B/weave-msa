package com.weave.scope.integration;

import com.weave.global.internalapi.InternalApiClient;
import com.weave.scope.exception.ScopeErrorCode;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/** 프로젝트 서비스의 문서 청크·기준선·멤버십 내부 API를 범위 판단에 제공한다. */
@Component
@ConditionalOnExpression("'${app.project.base-url:}'.length() > 0")
public class HttpScopeProjectGateway implements ScopeProjectGateway {
    private final InternalApiClient client;

    public HttpScopeProjectGateway(@Value("${app.project.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.project.timeout:3s}") Duration timeout) {
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout, ScopeErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    @Override
    public Map<UUID, ChunkView> getChunks(Collection<UUID> documentChunkIds) {
        return client.post("/internal/v1/projects/document-chunks/query", new Ids(documentChunkIds),
                new ParameterizedTypeReference<>() {
                });
    }

    @Override
    public Optional<UUID> findChunk(UUID documentVersionId, String paragraphRef, Integer pageNumber) {
        UriComponentsBuilder uri = UriComponentsBuilder
                .fromPath("/internal/v1/projects/document-chunks/find")
                .queryParam("documentVersionId", documentVersionId);
        if (paragraphRef != null) {
            uri.queryParam("paragraphRef", paragraphRef);
        }
        if (pageNumber != null) {
            uri.queryParam("pageNumber", pageNumber);
        }
        return client.getOptional(uri.toUriString(), ChunkId.class).map(ChunkId::documentChunkId);
    }

    @Override
    public BaselineSummary getBaselineSummary(UUID baselineId) {
        return client.get("/internal/v1/projects/baselines/{id}/summary", BaselineSummary.class, baselineId);
    }

    @Override public UUID getCurrentBaselineId(UUID projectId) {
        return client.get("/internal/v1/projects/{id}/baseline/current", Current.class, projectId).baselineId();
    }

    @Override
    public Optional<ProjectMembershipContext> findMembershipContext(UUID projectId) {
        return client.getOptional("/internal/v1/projects/{id}/membership", ProjectMembershipContext.class, projectId);
    }

    private record Ids(Collection<UUID> ids) {
    }

    private record ChunkId(UUID documentChunkId) {
    }
    private record Current(UUID baselineId) {}
}
