package com.weave.billing.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * acceptance_evidence — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "acceptance_evidence")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AcceptanceEvidence {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "acceptance_evidence_id", nullable = false, updatable = false)
    private UUID acceptanceEvidenceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "acceptance_record_id", nullable = false)
    private AcceptanceRecord acceptanceRecord;

    // FK -> file_object (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "file_object_id", nullable = false)
    private UUID fileObjectId;
    public static AcceptanceEvidence create(AcceptanceRecord record, UUID fileId) {
        AcceptanceEvidence e = new AcceptanceEvidence(); e.acceptanceRecord = record; e.fileObjectId = fileId; return e;
    }
}
