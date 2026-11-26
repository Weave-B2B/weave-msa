package com.weave.change.integration;

import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/** 프로젝트 서비스의 변경 검증·기준선 내부 API를 변경 처리에 제공한다. */
@Component
@ConditionalOnExpression("'${app.project.base-url:}'.length() > 0")
public class HttpChangeProjectGateway implements ChangeProjectGateway {
    private final InternalApiClient client;
    private final ApplicationEventPublisher eventPublisher;

    public HttpChangeProjectGateway(@Value("${app.project.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.project.timeout:3s}") Duration timeout,
            ApplicationEventPublisher eventPublisher) {
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout,
                ChangeRequestErrorCode.EXTERNAL_NOT_CONNECTED);
        this.eventPublisher = eventPublisher;
    }

    @Override
    public void requireProject(UUID projectId) {
        client.getOptional("/internal/v1/projects/{id}/require", Void.class, projectId);
    }

    @Override
    public void validateRequestAttachments(UUID projectId, Collection<UUID> fileObjectIds) {
        client.postNoContent("/internal/v1/projects/{id}/request-attachments/validate",
                new Ids(fileObjectIds), projectId);
    }

    @Override
    public Map<UUID, FileSummary> getFileSummaries(Collection<UUID> fileObjectIds) {
        return client.post("/internal/v1/projects/files/query", new Ids(fileObjectIds),
                new ParameterizedTypeReference<>() {
                });
    }

    @Override
    public Optional<ProjectMembershipContext> findMembershipContext(UUID projectId) {
        return client.getOptional("/internal/v1/projects/{id}/membership",
                ProjectMembershipContext.class, projectId);
    }

    @Override
    public boolean hasActiveBaseline(UUID projectId) {
        return client.get("/internal/v1/projects/{id}/baseline/active", Active.class, projectId).active();
    }

    @Override
    public UUID getCurrentBaselineId(UUID projectId) {
        return client.get("/internal/v1/projects/{id}/baseline/current", Current.class, projectId).baselineId();
    }

    @Override
    public void validateAgreementEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        client.postNoContent("/internal/v1/projects/{id}/agreement-evidence/validate",
                new Ids(fileObjectIds), projectId);
    }

    @Override
    public void validateAgreementReferences(UUID projectId, UUID baselineId, UUID documentVersionId) {
        client.postNoContent("/internal/v1/projects/{id}/agreement-references/validate",
                new References(baselineId, documentVersionId), projectId);
    }

    @Override
    public BaselineCreationResult createBaselineFromAgreement(AgreementBaselineCommand command) {
        BaselineCreationResult result = client.post("/internal/v1/projects/{id}/baselines/from-agreement",
                command, BaselineCreationResult.class, command.projectId());
        eventPublisher.publishEvent(new BaselineChangedEvent(command.projectId(), result.previousBaselineId(),
                result.baselineId(), result.baselineVersionNo(), command.requestedBy(), result.createdAt()));
        return result;
    }

    private record Ids(Collection<UUID> ids) {
    }

    private record References(UUID baselineId, UUID documentVersionId) {
    }

    private record Active(boolean active) {
    }

    private record Current(UUID baselineId) {
    }
}
