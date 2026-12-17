package com.weave.common.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** company_role_permission — 회사별 프로젝트 역할의 노출 권한 설정 */
@Entity
@Table(name = "company_role_permission")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CompanyRolePermission {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "company_role_permission_id", nullable = false, updatable = false)
    private UUID companyRolePermissionId;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "permission", nullable = false, length = 50, updatable = false)
    private String permission;

    @Column(name = "project_role", nullable = false, length = 30, updatable = false)
    private String projectRole;

    @Column(name = "allowed", nullable = false)
    private boolean allowed;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static CompanyRolePermission create(UUID companyId, String permission, String projectRole) {
        CompanyRolePermission row = new CompanyRolePermission();
        row.companyId = companyId;
        row.permission = permission;
        row.projectRole = projectRole;
        return row;
    }

    public void change(boolean allowed, UUID updatedBy) {
        this.allowed = allowed;
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
    }
}
