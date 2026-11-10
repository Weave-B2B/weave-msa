package com.weave.billing.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import com.weave.billing.domain.BillingConditionStatus;

/**
 * billing_condition — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "billing_condition")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingCondition {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "billing_condition_id", nullable = false, updatable = false)
    private UUID billingConditionId;

    // FK -> change_agreement (E파트 agreement) : 다른 파트는 ID로만 참조
    @Column(name = "change_agreement_id", nullable = false)
    private UUID changeAgreementId;

    @Column(name = "condition_text", nullable = false, columnDefinition = "text")
    private String conditionText;

    @Column(name = "condition_status", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    private BillingConditionStatus conditionStatus;

    // FK -> file_object (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "file_object_id")
    private UUID fileObjectId;

    // FK -> company_member (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_member_id")
    private UUID companyMemberId;

    @Column(name = "checked_at")
    private OffsetDateTime checkedAt;

    public static BillingCondition create(UUID agreementId, String text, UUID fileObjectId) {
        BillingCondition condition = new BillingCondition();
        condition.changeAgreementId = agreementId;
        condition.conditionText = text;
        condition.conditionStatus = BillingConditionStatus.PENDING;
        condition.fileObjectId = fileObjectId;
        return condition;
    }

    public void changeStatus(BillingConditionStatus status, UUID actorId, OffsetDateTime checkedAt) {
        this.conditionStatus = status;
        this.companyMemberId = actorId;
        this.checkedAt = checkedAt;
    }
}
