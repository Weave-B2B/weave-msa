package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * request_item — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "request_item", uniqueConstraints = {@UniqueConstraint(name = "uk_request_item_version_key", columnNames = {"review_version_id", "stable_item_key"})})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RequestItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "request_item_id", nullable = false, updatable = false)
    private UUID requestItemId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "review_version_id", nullable = false)
    private ReviewVersion reviewVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_source_id")
    private RequestSource requestSource;

    @Column(name = "stable_item_key", nullable = false)
    private UUID stableItemKey;

    @Column(name = "item_type", nullable = false, length = 30)
    private String itemType;

    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    @Column(name = "source_start")
    private Integer sourceStart;

    @Column(name = "source_end")
    private Integer sourceEnd;

    @Column(name = "item_origin", nullable = false, length = 30)
    private String itemOrigin;

    @Column(name = "item_edit_reason", columnDefinition = "text")
    private String itemEditReason;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by")
    private UUID createdBy;

    /** 원문 연결과 항목 식별 키는 유지하고, 새 ID의 항목을 만든다. */
    public RequestItem copyTo(
            ReviewVersion target,
            OffsetDateTime createdAt,
            UUID createdBy
    ) {
        RequestItem copy = new RequestItem();
        copy.reviewVersion = target;
        copy.requestSource = requestSource;
        copy.stableItemKey = stableItemKey;
        copy.itemType = itemType;
        copy.content = content;
        copy.sourceStart = sourceStart;
        copy.sourceEnd = sourceEnd;
        copy.itemOrigin = itemOrigin;
        copy.itemEditReason = itemEditReason;
        copy.createdAt = createdAt;
        copy.createdBy = createdBy;
        return copy;
    }
}
