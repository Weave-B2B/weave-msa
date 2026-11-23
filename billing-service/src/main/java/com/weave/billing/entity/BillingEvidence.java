package com.weave.billing.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * billing_evidence — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "billing_evidence")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingEvidence {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "billing_evidence_id", nullable = false, updatable = false)
    private UUID billingEvidenceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "billing_record_id", nullable = false)
    private BillingRecord billingRecord;

    // FK -> file_object (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "file_object_id", nullable = false)
    private UUID fileObjectId;
    public static BillingEvidence create(BillingRecord record, UUID fileId) {
        BillingEvidence e = new BillingEvidence(); e.billingRecord = record; e.fileObjectId = fileId; return e;
    }
}
