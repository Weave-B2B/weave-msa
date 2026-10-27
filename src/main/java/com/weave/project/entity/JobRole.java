package com.weave.project.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * job_role — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "job_role")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobRole {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "job_role_id", nullable = false, updatable = false)
    private UUID jobRoleId;

    // FK -> company (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "job_role_code", nullable = false, length = 50)
    private String jobRoleCode;

    @Column(name = "job_role_name", nullable = false, length = 100)
    private String jobRoleName;
}
