package com.weave.billing.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import com.weave.billing.domain.BillingEligibilityStatus;

/**
 * billing_candidate — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "billing_candidate", uniqueConstraints = @UniqueConstraint(name="uk_billing_candidate_agreement_item", columnNames="agreement_item_id"))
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
    @Enumerated(EnumType.STRING)
    private BillingEligibilityStatus eligibilityStatus;

    @Column(name = "checked_at")
    private OffsetDateTime checkedAt;

    // FK -> agreement_item (E파트 agreement) : 다른 파트는 ID로만 참조
    @Column(name = "agreement_item_id", nullable = false)
    private UUID agreementItemId;
    public static BillingCandidate create(UUID projectId, UUID agreementItemId, BigDecimal ratio,
            BillingEligibilityStatus status, OffsetDateTime now) {
        BillingCandidate c = new BillingCandidate(); c.projectId = projectId; c.agreementItemId = agreementItemId;
        c.billingRatio = ratio; c.eligibilityStatus = status; c.checkedAt = now; return c;
    }
    public void markExhausted() { eligibilityStatus = BillingEligibilityStatus.EXHAUSTED; }
}
