package com.weave.agreement.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * proposal_version — E파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "proposal_version", uniqueConstraints = @UniqueConstraint(
        name = "uk_proposal_review_version_no", columnNames = {"review_version_id", "proposal_version_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProposalVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "proposal_version_id", nullable = false, updatable = false)
    private UUID proposalVersionId;

    // FK -> review_version (B파트 changerequest) : 다른 파트는 ID로만 참조
    @Column(name = "review_version_id", nullable = false)
    private UUID reviewVersionId;

    @Column(name = "proposal_version_no", nullable = false)
    private Integer proposalVersionNo;

    @Column(name = "proposal_text", nullable = false, columnDefinition = "text")
    private String proposalText;

    @Column(name = "proposed_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal proposedAmount;

    @Column(name = "proposal_currency", nullable = false, length = 3)
    private String proposalCurrency;

    @Column(name = "proposal_content_hash", length = 64)
    private String proposalContentHash;

    @Column(name="calculation_snapshot_hash", length=64)
    private String calculationSnapshotHash;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name="registration_details", columnDefinition="jsonb")
    private com.weave.agreement.dto.AgreementDtos.RegistrationDetails registrationDetails;

    public void registerDetails(com.weave.agreement.dto.AgreementDtos.RegistrationDetails details) {
        if (frozenAt != null) throw new IllegalStateException("delivered proposal cannot be edited");
        registrationDetails = details;
    }
    public void rebindCalculation(String snapshotHash) {
        if (frozenAt != null) throw new IllegalStateException("delivered proposal cannot be edited");
        calculationSnapshotHash = snapshotHash;
    }
    public void bindCalculation(String snapshotHash) {
        if (calculationSnapshotHash != null) throw new IllegalStateException("calculation already bound");
        calculationSnapshotHash=snapshotHash;
    }

    @Column(name = "frozen_at")
    private OffsetDateTime frozenAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    public static ProposalVersion create(UUID reviewVersionId, int versionNo, String text,
            BigDecimal amount, String currency, String contentHash, UUID createdBy, OffsetDateTime now) {
        ProposalVersion proposal = new ProposalVersion();
        proposal.reviewVersionId = reviewVersionId;
        proposal.proposalVersionNo = versionNo;
        proposal.proposalText = text;
        proposal.proposedAmount = amount;
        proposal.proposalCurrency = currency;
        proposal.proposalContentHash = contentHash;
        proposal.createdBy = createdBy;
        proposal.createdAt = now;
        return proposal;
    }

    public static ProposalVersion create(UUID reviewVersionId,int versionNo,String text,BigDecimal amount,
            String currency,String contentHash,UUID createdBy,OffsetDateTime now,String snapshotHash) {
        var proposal=create(reviewVersionId,versionNo,text,amount,currency,contentHash,createdBy,now);
        proposal.bindCalculation(snapshotHash); return proposal;
    }

    public void updateDraft(String text, BigDecimal amount, String currency, String contentHash) {
        if (frozenAt != null) throw new IllegalStateException("delivered proposal cannot be edited");
        proposalText = text;
        proposedAmount = amount;
        proposalCurrency = currency;
        proposalContentHash = contentHash;
    }

    public void freeze(OffsetDateTime now) {
        if (frozenAt == null) frozenAt = now;
    }
}
