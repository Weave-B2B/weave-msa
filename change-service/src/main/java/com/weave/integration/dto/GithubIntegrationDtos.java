package com.weave.integration.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class GithubIntegrationDtos {

    private GithubIntegrationDtos() {
    }

    public record GithubAuthorizeUrlResponse(
            String authorizeUrl,
            String installUrl
    ) {
    }

    public record GithubInstallationView(
            long installationId,
            String accountLogin,
            String accountType,
            String targetType,
            String htmlUrl
    ) {
    }

    public record GithubConnectionView(
            UUID connectionId,
            String connectionStatus,
            String externalAccountId,
            String accountLogin,
            String accountLabel,
            String avatarUrl,
            String appSlug,
            String installUrl,
            boolean appInstalled,
            List<GithubInstallationView> installations,
            OffsetDateTime connectedAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record GithubRepositoryOptionView(
            long githubRepoId,
            String owner,
            String repoName,
            String fullName,
            String repoUrl,
            String defaultBranch,
            boolean isPrivate,
            String description,
            OffsetDateTime updatedAt
    ) {
    }

    public record GithubRepositorySelection(
            @NotNull Long githubRepoId,
            @NotBlank @Size(max = 255) String owner,
            @NotBlank @Size(max = 255) String repoName,
            @Size(max = 512) String fullName,
            @Size(max = 500) String repoUrl,
            @Size(max = 255) String defaultBranch,
            boolean isPrivate
    ) {
    }

    public record SaveGithubMappingsRequest(
            @NotNull @Valid List<GithubRepositorySelection> repositories
    ) {
    }

    public record GithubRepositoryMappingView(
            UUID repoMappingId,
            UUID projectId,
            long githubRepoId,
            String owner,
            String repoName,
            String fullName,
            String repoUrl,
            String defaultBranch,
            boolean isPrivate,
            boolean enabled,
            OffsetDateTime lastVerifiedAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record GithubRepoTestItem(
            long githubRepoId,
            String fullName,
            boolean ok,
            String message
    ) {
    }

    public record GithubTestResultView(
            boolean ok,
            String message,
            int totalCount,
            int accessibleCount,
            List<GithubRepoTestItem> results
    ) {
    }
}
