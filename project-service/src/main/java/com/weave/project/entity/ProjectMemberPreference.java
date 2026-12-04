package com.weave.project.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "project_member_preference", uniqueConstraints = @UniqueConstraint(
        name = "uk_project_preference_member", columnNames = {"project_id", "company_member_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectMemberPreference {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "project_preference_id", nullable = false)
    private UUID projectPreferenceId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;
    @Column(name = "company_member_id", nullable = false)
    private UUID companyMemberId;
    @Column(name = "favorite", nullable = false)
    private boolean favorite;
    @Column(name = "last_viewed_at")
    private OffsetDateTime lastViewedAt;
    public UUID getProjectId() { return project.getProjectId(); }
}
