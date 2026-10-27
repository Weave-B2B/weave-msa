package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * change_request — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "change_request")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "change_request_id", nullable = false, updatable = false)
    private UUID changeRequestId;

    // FK -> project (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    // FK -> company_member (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_member_id")
    private UUID companyMemberId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "review_version_id")
    private ReviewVersion reviewVersion;

    @Column(name = "cr_number", nullable = false, length = 100)
    private String crNumber;

    @Column(name = "change_request_title", nullable = false, length = 500)
    private String changeRequestTitle;

    @Column(name = "priority", nullable = false, length = 30)
    private String priority;

    @Column(name = "progress_status", nullable = false, length = 30)
    private String progressStatus;

    @Column(name = "needs_reanalysis", nullable = false)
    private Boolean needsReanalysis;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
}
