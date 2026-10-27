package com.weave.project.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * project — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "project")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    // FK -> company (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "customer_name", nullable = false, length = 255)
    private String customerName;

    @Column(name = "project_name", nullable = false, length = 255)
    private String projectName;

    @Column(name = "contract_type", nullable = false, length = 30)
    private String contractType;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "project_currency", nullable = false, length = 3)
    private String projectCurrency;

    @Column(name = "project_status", nullable = false, length = 30)
    private String projectStatus;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
}
