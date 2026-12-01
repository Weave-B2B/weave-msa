package com.weave.project.entity;

import com.weave.project.dto.RateGrade;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * role_rate — A파트 소유 (ERD v0.6). 단가는 1MD 기준.
 */
@Entity
@Table(name = "role_rate")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RoleRate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "role_rate_id", nullable = false, updatable = false)
    private UUID roleRateId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rate_card_version_id", nullable = false)
    private RateCardVersion rateCardVersion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_role_id", nullable = false)
    private JobRole jobRole;

    @Enumerated(EnumType.STRING)
    @Column(name = "grade", nullable = false, length = 16)
    private RateGrade grade;

    @Column(name = "internal_rate", nullable = false, precision = 18, scale = 2)
    private BigDecimal internalRate;

    @Column(name = "selling_rate", nullable = false, precision = 18, scale = 2)
    private BigDecimal sellingRate;

    /** 등록 원본이 검증된 기존 단가 행에 등급 메타데이터를 보완한다. */
    public void backfillGrade(RateGrade importedGrade) {
        if (grade != RateGrade.UNSPECIFIED) {
            throw new IllegalStateException("이미 등록된 단가 등급은 변경할 수 없습니다.");
        }
        grade = importedGrade;
    }

    public static RoleRate create(RateCardVersion rateCardVersion, JobRole jobRole,
                                  BigDecimal internalRate, BigDecimal sellingRate) {
        return create(rateCardVersion, jobRole, internalRate, sellingRate, RateGrade.UNSPECIFIED);
    }

    public static RoleRate create(RateCardVersion rateCardVersion, JobRole jobRole,
                                  BigDecimal internalRate, BigDecimal sellingRate, RateGrade grade) {
        RoleRate roleRate = new RoleRate();
        roleRate.grade = grade;
        roleRate.rateCardVersion = rateCardVersion;
        roleRate.jobRole = jobRole;
        roleRate.internalRate = internalRate;
        roleRate.sellingRate = sellingRate;
        return roleRate;
    }
}
