package com.weave.scope.entity;

import com.weave.global.exception.BusinessException;
import com.weave.scope.entity.enums.ConflictType;
import com.weave.scope.entity.enums.EvidenceOrigin;
import com.weave.scope.exception.ScopeErrorCode;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * item_evidence — C파트 소유 (ERD v0.6)
 */
@Entity
// AI 근거: 같은 분석이 같은 청크를 두 번 연결하지 못함.
// 수동 근거(ai_analysis_id NULL)는 이 제약에 걸리지 않아 중복을 서비스에서 확인한다 (C-07)
// 조건부 UNIQUE(WHERE ai_analysis_id IS NULL AND excluded_at IS NULL)는 JPA로 표현할 수 없어 마이그레이션 도입 시 SQL로 추가
@Table(name = "item_evidence", uniqueConstraints = @UniqueConstraint(
        name = "uk_item_evidence_item_chunk_analysis",
        columnNames = {"request_item_id", "document_chunk_id", "ai_analysis_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ItemEvidence {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "item_evidence_id", nullable = false, updatable = false)
    private UUID itemEvidenceId;

    // FK -> request_item (B파트 changerequest) : 다른 파트는 ID로만 참조
    @Column(name = "request_item_id", nullable = false)
    private UUID requestItemId;

    // FK -> document_chunk (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "document_chunk_id", nullable = false)
    private UUID documentChunkId;

    // FK -> ai_analysis (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "ai_analysis_id")
    private UUID aiAnalysisId;

    @Column(name = "quote", columnDefinition = "text")
    private String quote;

    @Enumerated(EnumType.STRING)
    @Column(name = "evidence_origin", nullable = false, length = 30)
    private EvidenceOrigin evidenceOrigin;

    @Enumerated(EnumType.STRING)
    @Column(name = "conflict_type", length = 30)
    private ConflictType conflictType;

    @Column(name = "location_verified", nullable = false)
    private Boolean locationVerified;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "excluded_at")
    private OffsetDateTime excludedAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "excluded_by")
    private UUID excludedBy;

    @Column(name = "exclusion_reason", columnDefinition = "text")
    private String exclusionReason;

    // PM이 직접 추가한 근거 (C-07): 출처는 MANUAL, AI 분석과 연결되지 않음
    public static ItemEvidence createManual(
            UUID requestItemId,
            UUID documentChunkId,
            String quote,
            ConflictType conflictType,
            boolean locationVerified,
            UUID createdBy,
            OffsetDateTime createdAt
    ) {
        ItemEvidence evidence = new ItemEvidence();
        evidence.requestItemId = requestItemId;
        evidence.documentChunkId = documentChunkId;
        evidence.quote = quote;
        evidence.evidenceOrigin = EvidenceOrigin.MANUAL;
        evidence.conflictType = conflictType;
        evidence.locationVerified = locationVerified;
        evidence.createdBy = createdBy;
        evidence.createdAt = createdAt;

        return evidence;
    }

    // AI 범위 분석 결과의 근거 (결과 처리기): 출처는 AI, 그 분석과 연결. 작성자 없음
    public static ItemEvidence createAi(
            UUID requestItemId,
            UUID documentChunkId,
            UUID aiAnalysisId,
            String quote,
            boolean locationVerified,
            OffsetDateTime createdAt
    ) {
        ItemEvidence evidence = new ItemEvidence();
        evidence.requestItemId = requestItemId;
        evidence.documentChunkId = documentChunkId;
        evidence.aiAnalysisId = aiAnalysisId;
        evidence.quote = quote;
        evidence.evidenceOrigin = EvidenceOrigin.AI;
        evidence.locationVerified = locationVerified;
        evidence.createdAt = createdAt;

        return evidence;
    }

    // 근거 제외 (C-08): 행은 지우지 않고 사유·제외자·시각만 기록한다
    public void exclude(String exclusionReason, UUID excludedBy, OffsetDateTime excludedAt) {
        if (this.excludedAt != null) {
            throw new BusinessException(ScopeErrorCode.EVIDENCE_ALREADY_EXCLUDED);
        }
        this.exclusionReason = exclusionReason;
        this.excludedBy = excludedBy;
        this.excludedAt = excludedAt;
    }
}
