package com.weave.common.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** project_member — G파트가 관리하는 프로젝트 구성원 연결 정보 (ERD v0.6). */
@Entity
@Table(name = "project_member")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectMember {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "project_member_id", nullable = false, updatable = false)
    private UUID projectMemberId;

    // project는 A 파트 소유이므로 FK 객체 대신 ID로만 참조한다.
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_member_id", nullable = false)
    private CompanyMember companyMember;

    @Column(name = "project_role", nullable = false, length = 30)
    private String projectRole;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "removed_at")
    private OffsetDateTime removedAt;

    // ERD상 company_member ID를 저장한다.
    @Column(name = "removed_by")
    private UUID removedBy;

    public static ProjectMember create(UUID projectId, CompanyMember companyMember, String projectRole) {
        ProjectMember member = new ProjectMember();
        member.projectId = projectId;
        member.companyMember = companyMember;
        member.projectRole = projectRole.trim();
        member.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        return member;
    }

    public void changeRole(String projectRole) {
        if (projectRole != null && !projectRole.isBlank()) {
            this.projectRole = projectRole.trim();
        }
    }

    public void remove(UUID removedByCompanyMemberId) {
        if (this.removedAt == null) {
            this.removedAt = OffsetDateTime.now(ZoneOffset.UTC);
            this.removedBy = removedByCompanyMemberId;
        }
    }

    public void reactivate(String projectRole) {
        changeRole(projectRole);
        this.removedAt = null;
        this.removedBy = null;
    }
}
