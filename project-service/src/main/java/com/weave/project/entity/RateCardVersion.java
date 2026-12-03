package com.weave.project.entity;

import com.weave.global.util.BusinessTime;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * rate_card_version — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "rate_card_version")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RateCardVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "rate_card_version_id", nullable = false, updatable = false)
    private UUID rateCardVersionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "rate_card_version_no", nullable = false)
    private Integer rateCardVersionNo;

    @Column(name = "hours_per_md", nullable = false, precision = 10, scale = 2)
    private BigDecimal hoursPerMd;

    @Column(name = "rate_currency", nullable = false, length = 3)
    private String rateCurrency;

    @Column(name = "rate_effective_date", nullable = false)
    private LocalDate rateEffectiveDate;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "is_project_override", nullable = false)
    private boolean projectOverride;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    public static RateCardVersion create(Project project, int rateCardVersionNo, BigDecimal hoursPerMd,
                                         String rateCurrency, LocalDate rateEffectiveDate, UUID createdBy, boolean projectOverride) {
        RateCardVersion version = new RateCardVersion();
        version.project = project;
        version.projectOverride = projectOverride;
        version.rateCardVersionNo = rateCardVersionNo;
        version.hoursPerMd = hoursPerMd;
        version.rateCurrency = rateCurrency;
        version.rateEffectiveDate = rateEffectiveDate;
        version.createdAt = BusinessTime.now();
        version.createdBy = createdBy;
        return version;
    }
}
