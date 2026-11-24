package com.weave.agreement.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * response_evidence — E파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "response_evidence", uniqueConstraints = @UniqueConstraint(
        name = "uk_response_evidence_file", columnNames = {"customer_response_id", "file_object_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ResponseEvidence {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "response_evidence_id", nullable = false, updatable = false)
    private UUID responseEvidenceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_response_id", nullable = false)
    private CustomerResponse customerResponse;

    // FK -> file_object (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "file_object_id", nullable = false)
    private UUID fileObjectId;

    public static ResponseEvidence create(CustomerResponse response, UUID fileObjectId) {
        ResponseEvidence evidence = new ResponseEvidence();
        evidence.customerResponse = response;
        evidence.fileObjectId = fileObjectId;
        return evidence;
    }
}
