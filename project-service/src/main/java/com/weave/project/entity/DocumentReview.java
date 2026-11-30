package com.weave.project.entity;

import com.weave.project.entity.enums.DocumentReviewStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 문서 검토 실행 (#127, 정책 5·6) — 문서 버전 비교 + AI 다중 문서 검토 한 번.
 * targets: 대상 문서 버전 [{documentVersionId, documentId, documentVersionNo}] (요청 순서).
 * target_key: 대상 버전 ID를 정렬해 만든 해시. 같은 조합의 결과를 다시 쓰고, 같은 조합의 동시 실행을 막는다.
 */
@Entity
@Table(name = "document_review")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DocumentReview {

    @Id
    @Column(name = "document_review_id", nullable = false, updatable = false)
    private UUID documentReviewId;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "target_key", nullable = false, length = 64)
    private String targetKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "targets", nullable = false, columnDefinition = "jsonb")
    private String targets;

    @Column(name = "as_of")
    private LocalDate asOf;

    @Column(name = "page_count", nullable = false)
    private Integer pageCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 30)
    private DocumentReviewStatus reviewStatus;

    @Column(name = "ai_analysis_id")
    private UUID aiAnalysisId;

    @Column(name = "error_code", length = 100)
    private String errorCode;

    @Column(name = "retryable", nullable = false)
    private boolean retryable;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unchecked", columnDefinition = "jsonb")
    private String unchecked;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "coverage", columnDefinition = "jsonb")
    private String coverage;

    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    public static DocumentReview queued(UUID projectId, String targetKey, String targets, LocalDate asOf, int pageCount,
                                        UUID requestedBy, OffsetDateTime now) {
        DocumentReview review = new DocumentReview();
        review.documentReviewId = UUID.randomUUID();
        review.projectId = projectId;
        review.targetKey = targetKey;
        review.targets = targets;
        review.asOf = asOf;
        review.pageCount = pageCount;
        review.reviewStatus = DocumentReviewStatus.QUEUED;
        review.requestedBy = requestedBy;
        review.requestedAt = now;
        return review;
    }

    public void attachAnalysis(UUID aiAnalysisId) {
        this.aiAnalysisId = aiAnalysisId;
    }

    public void complete(String unchecked, String coverage, OffsetDateTime now) {
        this.reviewStatus = DocumentReviewStatus.COMPLETED;
        this.unchecked = unchecked;
        this.coverage = coverage;
        this.errorCode = null;
        this.retryable = false;
        this.completedAt = now;
    }

    public void fail(String errorCode, boolean retryable, OffsetDateTime now) {
        this.reviewStatus = DocumentReviewStatus.FAILED;
        this.errorCode = errorCode;
        this.retryable = retryable;
        this.completedAt = now;
    }
}
