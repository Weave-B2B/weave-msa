package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * review_version — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "review_version", uniqueConstraints = @UniqueConstraint(
        name = "uk_review_version_cr_no",
        columnNames = {"change_request_id", "review_version_no"}
))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReviewVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "review_version_id", nullable = false, updatable = false)
    private UUID reviewVersionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "change_request_id", nullable = false)
    private ChangeRequest changeRequest;

    // FK -> project (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    // FK -> baseline (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "baseline_id", nullable = false)
    private UUID baselineId;

    @Column(name = "review_version_no", nullable = false)
    private Integer reviewVersionNo;

    @Column(name = "review_status", nullable = false, length = 30)
    private String reviewStatus;

    @Column(name = "review_commercial_decision", length = 30)
    private String reviewCommercialDecision;

    @Column(name = "commercial_reason", columnDefinition = "text")
    private String commercialReason;

    @Column(name = "schedule_status", nullable = false, length = 30)
    private String scheduleStatus;

    @Column(name = "additional_days", precision = 10, scale = 2)
    private BigDecimal additionalDays;

    @Column(name = "schedule_assumptions", columnDefinition = "text")
    private String scheduleAssumptions;

    @Column(name = "completion_required", nullable = false)
    private Boolean completionRequired;

    @Column(name = "acceptance_required", nullable = false)
    private Boolean acceptanceRequired;

    @Column(name = "review_content_hash", length = 64, columnDefinition = "char(64)")
    private String reviewContentHash;

    @Column(name = "frozen_at")
    private OffsetDateTime frozenAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "item_revision", nullable = false)
    private long itemRevision;

    public void advanceItemRevision() {
        itemRevision = Math.addExact(itemRevision, 1);
        reviewContentHash = null;
    }

    @Column(name = "question_revision", nullable = false)
    private long questionRevision;

    public void advanceQuestionRevision() {
        questionRevision = Math.addExact(questionRevision, 1);
        reviewContentHash = null;
    }

    /** 새 버전은 판단·산정·승인이 없는 DRAFT로 시작한다. */
    public static ReviewVersion createDraft(
            ChangeRequest changeRequest,
            UUID baselineId,
            int versionNo,
            OffsetDateTime createdAt,
            UUID createdBy
    ) {
        ReviewVersion review = new ReviewVersion();
        review.changeRequest = changeRequest;
        review.projectId = changeRequest.getProjectId();
        review.baselineId = baselineId;
        review.reviewVersionNo = versionNo;
        review.reviewStatus = "DRAFT";
        review.scheduleStatus = "UNKNOWN";
        // 초안의 초기값이다. 실행·검수 조건 확정은 이후 업무에서 수행한다.
        review.completionRequired = false;
        review.acceptanceRequired = false;
        review.createdAt = createdAt;
        review.createdBy = createdBy;
        return review;
    }

    /** 동결을 반복 요청해도 최초 동결 시각을 유지한다. */
    public void freeze(OffsetDateTime frozenAt) {
        if (this.frozenAt == null) {
            this.frozenAt = frozenAt;
            this.reviewStatus = "FROZEN";
        }
    }
}
