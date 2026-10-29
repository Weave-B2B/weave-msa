package com.weave.billing.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * actual_effort — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "actual_effort")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ActualEffort {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "actual_effort_id", nullable = false, updatable = false)
    private UUID actualEffortId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "execution_id", nullable = false)
    private Execution execution;

    // FK -> job_role (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "job_role_id", nullable = false)
    private UUID jobRoleId;

    @Column(name = "actual_md", nullable = false, precision = 10, scale = 2)
    private BigDecimal actualMd;

    @Column(name = "actual_internal_rate", precision = 18, scale = 2)
    private BigDecimal actualInternalRate;

    @Column(name = "effort_note", columnDefinition = "text")
    private String effortNote;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    public static ActualEffort create(Execution execution, UUID jobRoleId, BigDecimal md,
            BigDecimal rate, String note, UUID actorId, OffsetDateTime now) {
        ActualEffort e = new ActualEffort(); e.execution = execution; e.jobRoleId = jobRoleId;
        e.actualMd = md; e.actualInternalRate = rate; e.effortNote = note;
        e.createdBy = actorId; e.createdAt = now; return e;
    }
    public void update(BigDecimal md, BigDecimal rate, String note) {
        actualMd = md; actualInternalRate = rate; effortNote = note;
    }
}
