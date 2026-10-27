package com.weave.project.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * baseline — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "baseline")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Baseline {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "baseline_id", nullable = false, updatable = false)
    private UUID baselineId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "baseline_version_no", nullable = false)
    private Integer baselineVersionNo;

    @Column(name = "baseline_effective_date")
    private LocalDate baselineEffectiveDate;

    @Column(name = "baseline_status", nullable = false, length = 30)
    private String baselineStatus;

    @Column(name = "change_reason", columnDefinition = "text")
    private String changeReason;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
}
