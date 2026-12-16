package com.weave.changerequest.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.util.List;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * request_item — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "request_item", uniqueConstraints = @UniqueConstraint(
        name = "uk_request_item_active_key",
        columnNames = {"review_version_id", "active_stable_item_key"}
))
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

    @Column(name = "change_kind", length = 30)
    private String changeKind;

    /** 고객 의도(change_request·confirmation·inform 등). NULL이면 이전 기준으로 분석된 항목 (ItemIntents) */
    @Column(name = "intent", length = 30)
    private String intent;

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

    @Column(name = "retired_at")
    private OffsetDateTime retiredAt;

    @Column(name = "retired_by")
    private UUID retiredBy;

    @Column(name = "retirement_reason", columnDefinition = "text")
    private String retirementReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "predecessor_item_ids", nullable = false, columnDefinition = "jsonb")
    private List<UUID> predecessorItemIds = List.of();

    // PostgreSQL이 자동 계산한다. 제외된 항목은 null이 되어 이력 간 같은 키를 허용한다.
    @Column(name = "active_stable_item_key", insertable = false, updatable = false,
            columnDefinition = "uuid generated always as (case when retired_at is null then stable_item_key else null end) stored")
    private UUID activeStableItemKey;

    public boolean retired() {
        return retiredAt != null;
    }

    public void retire(OffsetDateTime at, UUID actorId, String reason) {
        if (retiredAt == null) {
            retiredAt = at;
            retiredBy = actorId;
            retirementReason = reason;
        }
    }

    public static RequestItem createManual(
            ReviewVersion review, RequestSource source, UUID stableItemKey,
            String type, String changeKind, String intent, String content, Integer start, Integer end,
            String reason, List<UUID> predecessors, OffsetDateTime at, UUID actorId
    ) {
        RequestItem item = new RequestItem();
        item.reviewVersion = review;
        item.requestSource = source;
        item.stableItemKey = stableItemKey;
        item.itemType = type;
        item.changeKind = changeKind;
        item.intent = intent;
        item.content = content;
        item.sourceStart = start;
        item.sourceEnd = end;
        item.itemOrigin = "HUMAN";
        item.itemEditReason = reason;
        item.predecessorItemIds = List.copyOf(predecessors);
        item.createdAt = at;
        item.createdBy = actorId;
        return item;
    }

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
        copy.changeKind = changeKind;
        copy.intent = intent;
        copy.content = content;
        copy.sourceStart = sourceStart;
        copy.sourceEnd = sourceEnd;
        copy.itemOrigin = itemOrigin;
        copy.itemEditReason = itemEditReason;
        copy.predecessorItemIds = List.of(requestItemId);
        copy.createdAt = createdAt;
        copy.createdBy = createdBy;
        return copy;
    }
}
