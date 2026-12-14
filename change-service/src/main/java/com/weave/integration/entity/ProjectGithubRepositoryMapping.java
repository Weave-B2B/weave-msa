package com.weave.integration.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * project_github_repository_mapping — 사용자별·Weave 프로젝트별 복수 GitHub 저장소 매핑.
 * GitHub 저장소 이름 변경(rename)에 대응하기 위해 github_repo_id(고유 ID)를 기본 식별자로 사용한다.
 */
@Entity
@Table(name = "project_github_repository_mapping")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectGithubRepositoryMapping {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "repo_mapping_id", nullable = false, updatable = false)
    private UUID repoMappingId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "company_member_id", nullable = false, updatable = false)
    private UUID companyMemberId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "connection_id", nullable = false)
    private ExternalOAuthConnection connection;

    @Column(name = "github_repo_id", nullable = false, updatable = false)
    private Long githubRepoId;

    @Column(name = "owner", nullable = false, length = 255)
    private String owner;

    @Column(name = "repo_name", nullable = false, length = 255)
    private String repoName;

    @Column(name = "full_name", nullable = false, length = 512)
    private String fullName;

    @Column(name = "repo_url", nullable = false, length = 500)
    private String repoUrl;

    @Column(name = "default_branch", length = 255)
    private String defaultBranch;

    @Column(name = "is_private", nullable = false)
    private boolean isPrivate;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "last_verified_at")
    private OffsetDateTime lastVerifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static ProjectGithubRepositoryMapping create(
            UUID projectId,
            UUID companyMemberId,
            ExternalOAuthConnection connection,
            Long githubRepoId,
            String owner,
            String repoName,
            String fullName,
            String repoUrl,
            String defaultBranch,
            boolean isPrivate,
            OffsetDateTime now) {
        ProjectGithubRepositoryMapping mapping = new ProjectGithubRepositoryMapping();
        mapping.projectId = projectId;
        mapping.companyMemberId = companyMemberId;
        mapping.connection = connection;
        mapping.githubRepoId = githubRepoId;
        mapping.owner = owner;
        mapping.repoName = repoName;
        mapping.fullName = fullName;
        mapping.repoUrl = repoUrl;
        mapping.defaultBranch = defaultBranch;
        mapping.isPrivate = isPrivate;
        mapping.enabled = true;
        mapping.lastVerifiedAt = now;
        mapping.createdAt = now;
        mapping.updatedAt = now;
        return mapping;
    }

    public void updateMetadata(
            ExternalOAuthConnection connection,
            String owner,
            String repoName,
            String fullName,
            String repoUrl,
            String defaultBranch,
            boolean isPrivate,
            boolean enabled,
            OffsetDateTime now) {
        this.connection = connection;
        this.owner = owner;
        this.repoName = repoName;
        this.fullName = fullName;
        this.repoUrl = repoUrl;
        this.defaultBranch = defaultBranch;
        this.isPrivate = isPrivate;
        this.enabled = enabled;
        this.lastVerifiedAt = now;
        this.updatedAt = now;
    }

    public void markVerified(OffsetDateTime now) {
        this.lastVerifiedAt = now;
        this.updatedAt = now;
    }

    public void setEnabled(boolean enabled, OffsetDateTime now) {
        this.enabled = enabled;
        this.updatedAt = now;
    }
}
