package com.weave.billing.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * billing_candidate — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "billing_candidate")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingCandidate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "billing_candidate_id", nullable = false, updatable = false)
    private UUID billingCandidateId;

    // FK -> project (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "billing_ratio", nullable = false, precision = 5, scale = 2)
    private BigDecimal billingRatio;

    @Column(name = "eligibility_status", nullable = false, length = 30)
    private String eligibilityStatus;

    @Column(name = "checked_at")
    private OffsetDateTime checkedAt;

    // FK -> agreement_item (E파트 agreement) : 다른 파트는 ID로만 참조
    @Column(name = "agreement_item_id", nullable = false)
    private UUID agreementItemId;
}
