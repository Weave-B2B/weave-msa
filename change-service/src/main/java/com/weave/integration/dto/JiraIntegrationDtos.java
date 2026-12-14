package com.weave.integration.dto;

import com.weave.integration.entity.ExternalOAuthConnection;
import com.weave.integration.entity.IntegrationConnectionStatus;
import com.weave.integration.entity.ProjectIntegrationMapping;
import jakarta.validation.constraints.NotBlank;
import java.time.OffsetDateTime;
import java.util.UUID;

public final class JiraIntegrationDtos {

    private JiraIntegrationDtos() {
    }

    public record AuthorizeUrlResponse(String authorizeUrl) {
    }

    public record JiraConnectionView(
            UUID connectionId,
            String provider,
            IntegrationConnectionStatus connectionStatus,
            String externalAccountId,
            String accountLabel,
            String scopes,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
        public static JiraConnectionView from(ExternalOAuthConnection conn) {
            return new JiraConnectionView(
                    conn.getConnectionId(),
                    conn.getProvider().name(),
                    conn.getConnectionStatus(),
                    conn.getExternalAccountId(),
                    conn.getAccountLabel(),
                    conn.getScopes(),
                    conn.getCreatedAt(),
                    conn.getUpdatedAt()
            );
        }
    }

    public record JiraSiteView(
            String cloudId,
            String name,
            String url
    ) {
    }

    public record JiraProjectOptionView(
            String projectId,
            String projectKey,
            String name
    ) {
    }

    public record SaveJiraMappingRequest(
            @NotBlank String cloudId,
            @NotBlank String jiraProjectKey
    ) {
    }

    public record JiraMappingView(
            UUID mappingId,
            UUID projectId,
            String cloudId,
            String siteUrl,
            String siteName,
            String jiraProjectId,
            String jiraProjectKey,
            String jiraProjectName,
            boolean enabled,
            OffsetDateTime lastTestedAt,
            OffsetDateTime updatedAt,
            boolean sharedWithProject
    ) {
        public static JiraMappingView from(ProjectIntegrationMapping m) {
            return new JiraMappingView(
                    m.getMappingId(),
                    m.getProjectId(),
                    m.getSiteId(),
                    m.getSiteUrl(),
                    m.getSiteName(),
                    m.getExternalProjectId(),
                    m.getExternalProjectKey(),
                    m.getExternalProjectName(),
                    m.isEnabled(),
                    m.getLastTestedAt(),
                    m.getUpdatedAt(),
                    m.isSharedWithProject()
            );
        }
    }

    public record JiraTestResultView(
            boolean ok,
            String message,
            OffsetDateTime testedAt
    ) {
    }
}
