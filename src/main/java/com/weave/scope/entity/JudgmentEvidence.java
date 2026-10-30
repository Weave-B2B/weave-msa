package com.weave.scope.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * judgment_evidence — C파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "judgment_evidence", uniqueConstraints = @UniqueConstraint(
        name = "uk_judgment_evidence_judgment_evidence",
        columnNames = {"pm_judgment_id", "item_evidence_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JudgmentEvidence {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "judgment_evidence_id", nullable = false, updatable = false)
    private UUID judgmentEvidenceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pm_judgment_id", nullable = false)
    private PmJudgment pmJudgment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_evidence_id", nullable = false)
    private ItemEvidence itemEvidence;

    public static JudgmentEvidence create(PmJudgment pmJudgment, ItemEvidence itemEvidence) {
        JudgmentEvidence judgmentEvidence = new JudgmentEvidence();
        judgmentEvidence.pmJudgment = pmJudgment;
        judgmentEvidence.itemEvidence = itemEvidence;

        return judgmentEvidence;
    }
}
