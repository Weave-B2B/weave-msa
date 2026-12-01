package com.weave.common.ai.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ai_analysis — G파트 소유 (ERD v0.6)
 * 공통 관리 담당 미정 — G(common) 아래 ai 하위 패키지에 배치. 추후 별도 aianalysis 모듈로 분리 가능.
 */
@Entity
@Table(name = "ai_analysis")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AiAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "ai_analysis_id", nullable = false, updatable = false)
    private UUID aiAnalysisId;

    // FK -> review_version (B파트 changerequest) : 다른 파트는 ID로만 참조
    @Column(name = "review_version_id", nullable = false)
    private UUID reviewVersionId;

    @Column(name = "analysis_type", nullable = false, length = 30)
    private String analysisType;

    @Column(name = "model_id", length = 255)
    private String modelId;

    @Column(name = "prompt_version", length = 100)
    private String promptVersion;

    // DB는 varchar(64)다(V1 baseline). columnDefinition = "char(64)"는 PostgreSQL에서 bpchar(Types#CHAR)로 읽혀
    // Hibernate validate가 실패한다. 길이만 지정한다.
    @Column(name = "input_hash", length = 64)
    private String inputHash;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_snapshot", columnDefinition = "jsonb")
    private String inputSnapshot;

    @Column(name = "analysis_status", nullable = false, length = 30)
    private String analysisStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result", columnDefinition = "jsonb")
    private String result;

    @Column(name = "error_code", length = 100)
    private String errorCode;

    @Column(name = "retry_count", nullable = false)
    private Integer retryCount;

    @Column(name = "analysis_created_at", nullable = false)
    private OffsetDateTime analysisCreatedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "requested_by")
    private UUID requestedBy;

    @Column(name = "retryable")
    private Boolean retryable;

    public static AiAnalysis pendingProposalDraft(UUID reviewVersionId, UUID requestedBy,
            String inputHash, OffsetDateTime now) {
        AiAnalysis analysis = new AiAnalysis();
        analysis.reviewVersionId = reviewVersionId;
        analysis.analysisType = "PROPOSAL_DRAFT";
        analysis.inputHash = inputHash;
        analysis.analysisStatus = "PENDING";
        analysis.retryCount = 0;
        analysis.analysisCreatedAt = now;
        analysis.requestedBy = requestedBy;
        analysis.retryable = true;
        return analysis;
    }

    public static AiAnalysis queued(UUID reviewVersionId, String analysisType, String inputSnapshot,
                                    String inputHash, UUID requestedBy, OffsetDateTime requestedAt) {
        AiAnalysis analysis = new AiAnalysis();
        analysis.reviewVersionId = reviewVersionId;
        analysis.analysisType = analysisType;
        analysis.inputSnapshot = inputSnapshot;
        analysis.inputHash = inputHash;
        analysis.analysisStatus = "QUEUED";
        analysis.retryCount = 0;
        analysis.analysisCreatedAt = requestedAt;
        analysis.requestedBy = requestedBy;
        analysis.retryable = false;
        return analysis;
    }

    public void complete(String output, OffsetDateTime completedAt) {
        this.result = output;
        this.analysisStatus = "COMPLETED";
        this.errorCode = null;
        this.retryable = false;
        this.completedAt = completedAt;
    }

    public void fail(String failureCode, boolean canRetry, OffsetDateTime completedAt) {
        this.analysisStatus = "FAILED";
        this.errorCode = failureCode;
        this.retryable = canRetry;
        this.completedAt = completedAt;
    }

    /** G-12: 재시도 가능한 FAILED 분석을 다시 QUEUED로 돌린다. 원본 입력(input_snapshot)을 그대로 재사용한다. */
    public void requeueForRetry(OffsetDateTime requestedAt) {
        this.analysisStatus = "QUEUED";
        this.errorCode = null;
        this.completedAt = null;
        this.retryable = false;
        this.retryCount = retryCount == null ? 1 : retryCount + 1;
        this.analysisCreatedAt = requestedAt;
    }
}
