package com.weave.estimate.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.AccessLevel;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Immutable calculation inputs/results. Existing Run payloads retain the same snapshot identity. */
@Entity
@Table(name = "estimate_calculation_snapshot", indexes = @Index(name="ix_estimate_calc_review", columnList="review_version_id,sequence_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EstimateCalculationSnapshot {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name="sequence_id") private Long sequenceId;
    @Column(name="review_version_id", nullable=false, updatable=false) private UUID reviewVersionId;
    @Column(name="input_hash", nullable=false, length=64, updatable=false) private String inputHash;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name="payload", nullable=false, columnDefinition="jsonb", updatable=false) private String payload;
    @Column(name="created_by", updatable=false) private UUID createdBy;
    @Column(name="created_at", nullable=false, updatable=false) private OffsetDateTime createdAt;
    public static EstimateCalculationSnapshot create(UUID review, String hash, String payload, UUID actor, OffsetDateTime at) {
        var row=new EstimateCalculationSnapshot(); row.reviewVersionId=review; row.inputHash=hash;
        row.payload=payload; row.createdBy=actor; row.createdAt=at; return row;
    }
}
