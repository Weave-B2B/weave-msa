package com.weave.estimate.entity;

import com.weave.estimate.dto.EstimateEffortRule;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.List;
import java.util.ArrayList;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * estimate_line — D파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "estimate_line")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EstimateLine {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "estimate_line_id", nullable = false, updatable = false)
    private UUID estimateLineId;

    // FK -> request_item (B파트 changerequest) : 다른 파트는 ID로만 참조
    @Column(name = "request_item_id", nullable = false)
    private UUID requestItemId;

    // FK -> role_rate (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "role_rate_id")
    private UUID roleRateId;

    // FK -> job_role (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "job_role_id", nullable = false)
    private UUID jobRoleId;

    @Column(name = "task", nullable = false, columnDefinition = "text")
    private String task;

    @Column(name = "estimated_md", nullable = false, precision = 10, scale = 2)
    private BigDecimal estimatedMd;

    @Column(name = "internal_rate_snapshot", nullable = false, precision = 18, scale = 2)
    private BigDecimal internalRateSnapshot;

    @Column(name = "selling_rate_snapshot", nullable = false, precision = 18, scale = 2)
    private BigDecimal sellingRateSnapshot;

    @Column(name = "billable", nullable = false)
    private boolean billable = true;

    public void setBillable(boolean billable) { this.billable = billable; }

    @Column(name = "assumptions", columnDefinition = "text")
    private String assumptions;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "effort_rule", columnDefinition = "jsonb", updatable = false)
    private EstimateEffortRule effortRule;

    public void recordEffortRule(EstimateEffortRule rule) {
        this.effortRule = rule;
    }

    @Column(name = "shared_work_key", length = 120)
    private String sharedWorkKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "linked_item_ids", columnDefinition = "jsonb", nullable = false)
    private List<UUID> linkedItemIds = new ArrayList<>();

    public void linkItems(List<UUID> ids) {
        if (ids == null || ids.isEmpty() || !ids.contains(requestItemId)) {
            throw new IllegalArgumentException("산정 라인의 주 항목을 포함한 연결 항목이 필요합니다.");
        }
        this.linkedItemIds = new ArrayList<>(new java.util.TreeSet<>(ids));
    }

    @Column(name = "estimate_status", nullable = false, length = 30)
    private String estimateStatus;

    @Column(name = "estimate_edit_reason", columnDefinition = "text")
    private String estimateEditReason;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "confirmed_by")
    private UUID confirmedBy;

    public static EstimateLine create(
            UUID requestItemId,
            UUID roleRateId,
            UUID jobRoleId,
            String task,
            BigDecimal estimatedMd,
            BigDecimal internalRateSnapshot,
            BigDecimal sellingRateSnapshot,
            String assumptions,
            String estimateStatus,
            UUID createdBy,
            OffsetDateTime createdAt
    ) {
        return create(requestItemId, roleRateId, jobRoleId, task, estimatedMd,
                internalRateSnapshot, sellingRateSnapshot, assumptions, null, estimateStatus, createdBy, createdAt);
    }

    public static EstimateLine create(
            UUID requestItemId,
            UUID roleRateId,
            UUID jobRoleId,
            String task,
            BigDecimal estimatedMd,
            BigDecimal internalRateSnapshot,
            BigDecimal sellingRateSnapshot,
            String assumptions,
            String sharedWorkKey,
            String estimateStatus,
            UUID createdBy,
            OffsetDateTime createdAt
    ) {
        EstimateLine line = new EstimateLine();
        line.requestItemId = requestItemId;
        line.linkedItemIds = new ArrayList<>(List.of(requestItemId));
        line.roleRateId = roleRateId;
        line.jobRoleId = jobRoleId;
        line.task = task;
        line.estimatedMd = estimatedMd;
        line.internalRateSnapshot = internalRateSnapshot;
        line.sellingRateSnapshot = sellingRateSnapshot;
        line.assumptions = assumptions;
        line.sharedWorkKey = sharedWorkKey;
        line.estimateStatus = (estimateStatus != null && !estimateStatus.isBlank()) ? estimateStatus : "DRAFT";
        line.createdBy = createdBy;
        line.createdAt = createdAt;
        return line;
    }

    public void update(
            String task,
            UUID jobRoleId,
            UUID roleRateId,
            BigDecimal estimatedMd,
            BigDecimal internalRateSnapshot,
            BigDecimal sellingRateSnapshot,
            String assumptions,
            String estimateEditReason
    ) {
        if (task != null && !task.isBlank()) {
            this.task = task;
        }
        if (jobRoleId != null) {
            this.jobRoleId = jobRoleId;
        }
        if (roleRateId != null) {
            this.roleRateId = roleRateId;
        }
        if (estimatedMd != null) {
            this.estimatedMd = estimatedMd;
        }
        if (internalRateSnapshot != null) {
            this.internalRateSnapshot = internalRateSnapshot;
        }
        if (sellingRateSnapshot != null) {
            this.sellingRateSnapshot = sellingRateSnapshot;
        }
        this.assumptions = assumptions;
        this.estimateEditReason = estimateEditReason;
    }

    public void confirm(UUID confirmedBy, OffsetDateTime confirmedAt) {
        this.confirmedBy = confirmedBy;
        this.confirmedAt = confirmedAt;
        this.estimateStatus = "CONFIRMED";
    }
}
