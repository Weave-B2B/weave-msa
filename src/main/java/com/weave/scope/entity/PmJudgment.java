package com.weave.scope.entity;

import com.weave.scope.entity.enums.ScopeStatus;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * pm_judgment — C파트 소유 (ERD v0.6)
 */
@Entity
// 판단 이력 조회(C-10): 요청 항목별 최신순
@Table(name = "pm_judgment", indexes = @Index(
        name = "idx_pm_judgment_item_judged_at", columnList = "request_item_id, judged_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PmJudgment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "pm_judgment_id", nullable = false, updatable = false)
    private UUID pmJudgmentId;

    // FK -> request_item (B파트 changerequest) : 다른 파트는 ID로만 참조
    @Column(name = "request_item_id", nullable = false)
    private UUID requestItemId;

    // FK -> company_member (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_member_id", nullable = false)
    private UUID companyMemberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_status", nullable = false, length = 30)
    private ScopeStatus scopeStatus;

    @Column(name = "judgment_reason", columnDefinition = "text")
    private String judgmentReason;

    @Column(name = "judged_at", nullable = false)
    private OffsetDateTime judgedAt;

    // append-only: 판단을 바꿀 때도 새 행을 만든다 (기존 행 수정 X)
    public static PmJudgment create(
            UUID requestItemId,
            UUID companyMemberId,
            ScopeStatus scopeStatus,
            String judgmentReason,
            OffsetDateTime judgedAt
    ) {
        PmJudgment judgment = new PmJudgment();
        judgment.requestItemId = requestItemId;
        judgment.companyMemberId = companyMemberId;
        judgment.scopeStatus = scopeStatus;
        judgment.judgmentReason = judgmentReason;
        judgment.judgedAt = judgedAt;

        return judgment;
    }
}
