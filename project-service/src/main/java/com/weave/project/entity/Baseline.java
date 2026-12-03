package com.weave.project.entity;

import com.weave.global.util.BusinessTime;
import com.weave.project.entity.enums.BaselineStatus;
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

    @Enumerated(EnumType.STRING)
    @Column(name = "baseline_status", nullable = false, length = 30)
    private BaselineStatus baselineStatus;

    @Column(name = "change_reason", columnDefinition = "text")
    private String changeReason;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    /** E의 최종 변경 합의로 생성된 기준선인 경우 그 합의 ID. 다른 파트 엔티티 FK는 강제하지 않는다. */
    @Column(name = "change_agreement_id", unique = true)
    private UUID changeAgreementId;

    /** 새 기준선은 ACTIVE로 만든다 (이전 ACTIVE는 서비스에서 SUPERSEDED로 바꾼다) */
    public static Baseline createActive(Project project, int baselineVersionNo, LocalDate effectiveDate,
                                        String changeReason, UUID createdBy) {
        Baseline baseline = new Baseline();
        baseline.project = project;
        baseline.baselineVersionNo = baselineVersionNo;
        baseline.baselineEffectiveDate = effectiveDate;
        baseline.baselineStatus = BaselineStatus.ACTIVE;
        baseline.changeReason = changeReason;
        baseline.createdAt = BusinessTime.now();
        baseline.createdBy = createdBy;
        return baseline;
    }

    /** 화면 "기준 종료/삭제" 시각·처리자 (화면 기준 추가, ERD 반영 필요) */
    @Column(name = "ended_at")
    private OffsetDateTime endedAt;

    @Column(name = "ended_by")
    private UUID endedBy;

    /** 휴지통 (삭제 시각·처리자) */
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "deleted_by")
    private UUID deletedBy;

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void delete(UUID memberId) {
        this.deletedAt = BusinessTime.now();
        this.deletedBy = memberId;
    }

    public void restore() {
        this.deletedAt = null;
        this.deletedBy = null;
    }

    public boolean isActive() {
        return baselineStatus == BaselineStatus.ACTIVE;
    }

    public void supersede() {
        this.baselineStatus = BaselineStatus.SUPERSEDED;
    }

    public void end(UUID endedBy) {
        this.baselineStatus = BaselineStatus.ENDED;
        this.endedAt = BusinessTime.now();
        this.endedBy = endedBy;
    }

    public void linkChangeAgreement(UUID changeAgreementId) {
        if (changeAgreementId == null) {
            throw new IllegalArgumentException("changeAgreementId is required");
        }
        if (this.changeAgreementId != null && !this.changeAgreementId.equals(changeAgreementId)) {
            throw new IllegalStateException("baseline is already linked to another agreement");
        }
        this.changeAgreementId = changeAgreementId;
    }
}
