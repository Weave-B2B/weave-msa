package com.weave.integration.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * project_integration_mapping — 사용자별·Weave 프로젝트별 외부 프로젝트 매핑.
 * 분석 실행 주체(company_member_id)와 Weave 프로젝트(project_id) 기준으로 조회 범위를 격리한다.
 */
@Entity
@Table(name = "project_integration_mapping")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectIntegrationMapping {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "mapping_id", nullable = false, updatable = false)
    private UUID mappingId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "company_member_id", nullable = false, updatable = false)
    private UUID companyMemberId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "connection_id", nullable = false)
    private ExternalOAuthConnection connection;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30, updatable = false)
    private IntegrationProvider provider;

    @Column(name = "site_id", nullable = false, length = 255)
    private String siteId;

    @Column(name = "site_url", nullable = false, length = 500)
    private String siteUrl;

    @Column(name = "site_name", length = 255)
    private String siteName;

    @Column(name = "external_project_id", nullable = false, length = 100)
    private String externalProjectId;

    @Column(name = "external_project_key", nullable = false, length = 50)
    private String externalProjectKey;

    @Column(name = "external_project_name", length = 255)
    private String externalProjectName;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "shared_with_project", nullable = false)
    private boolean sharedWithProject;

    public void setSharedWithProject(boolean shared, OffsetDateTime now) {
        this.sharedWithProject = shared;
        this.updatedAt = now;
    }

    @Column(name = "last_tested_at")
    private OffsetDateTime lastTestedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static ProjectIntegrationMapping create(
            UUID projectId,
            UUID companyMemberId,
            ExternalOAuthConnection connection,
            IntegrationProvider provider,
            String siteId,
            String siteUrl,
            String siteName,
            String externalProjectId,
            String externalProjectKey,
            String externalProjectName,
            OffsetDateTime now) {
        ProjectIntegrationMapping mapping = new ProjectIntegrationMapping();
        mapping.projectId = projectId;
        mapping.companyMemberId = companyMemberId;
        mapping.connection = connection;
        mapping.provider = provider;
        mapping.siteId = siteId;
        mapping.siteUrl = siteUrl;
        mapping.siteName = siteName;
        mapping.externalProjectId = externalProjectId;
        mapping.externalProjectKey = externalProjectKey;
        mapping.externalProjectName = externalProjectName;
        mapping.enabled = true;
        mapping.createdAt = now;
        mapping.updatedAt = now;
        return mapping;
    }

    public void updateMapping(
            ExternalOAuthConnection connection,
            String siteId,
            String siteUrl,
            String siteName,
            String externalProjectId,
            String externalProjectKey,
            String externalProjectName,
            OffsetDateTime now) {
        // A different external target must be explicitly shared again.
        if (!java.util.Objects.equals(this.siteId, siteId)
                || !java.util.Objects.equals(this.externalProjectId, externalProjectId)
                || !java.util.Objects.equals(this.connection.getConnectionId(), connection.getConnectionId())) {
            this.sharedWithProject = false;
        }
        this.connection = connection;
        this.siteId = siteId;
        this.siteUrl = siteUrl;
        this.siteName = siteName;
        this.externalProjectId = externalProjectId;
        this.externalProjectKey = externalProjectKey;
        this.externalProjectName = externalProjectName;
        this.enabled = true;
        this.updatedAt = now;
    }

    public void markTested(OffsetDateTime now) {
        this.lastTestedAt = now;
        this.updatedAt = now;
    }

    public void setEnabled(boolean enabled, OffsetDateTime now) {
        this.enabled = enabled;
        this.updatedAt = now;
    }
}
