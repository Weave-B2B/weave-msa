package com.weave.estimate.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * internal_approval — D파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "internal_approval")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InternalApproval {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "internal_approval_id", nullable = false, updatable = false)
    private UUID internalApprovalId;

    // FK -> proposal_version (E파트 agreement) : 다른 파트는 ID로만 참조
    @Column(name = "proposal_version_id", nullable = false)
    private UUID proposalVersionId;

    // FK -> company_member (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_member_id", nullable = false)
    private UUID companyMemberId;

    // FK -> company_member (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "requester_member_id", nullable = false)
    private UUID requesterMemberId;

    @Column(name = "internal_approval_status", nullable = false, length = 30)
    private String internalApprovalStatus;

    @Column(name = "approval_reason", columnDefinition = "text")
    private String approvalReason;

    @Column(name = "approved_content_hash", length = 64, columnDefinition = "char(64)")
    private String approvedContentHash;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "approval_decided_at")
    private OffsetDateTime approvalDecidedAt;

    public void supersede() { this.internalApprovalStatus = "SUPERSEDED"; }

    public static InternalApproval create(
            UUID proposalVersionId,
            UUID companyMemberId,
            UUID requesterMemberId,
            String internalApprovalStatus,
            String approvalReason,
            String approvedContentHash,
            OffsetDateTime requestedAt,
            OffsetDateTime approvalDecidedAt
    ) {
        InternalApproval approval = new InternalApproval();
        approval.proposalVersionId = proposalVersionId;
        approval.companyMemberId = companyMemberId;
        approval.requesterMemberId = requesterMemberId;
        approval.internalApprovalStatus = internalApprovalStatus;
        approval.approvalReason = approvalReason;
        approval.approvedContentHash = approvedContentHash;
        approval.requestedAt = requestedAt;
        approval.approvalDecidedAt = approvalDecidedAt;
        return approval;
    }

    public static InternalApproval createApproved(
            UUID proposalVersionId,
            UUID companyMemberId,
            UUID requesterMemberId,
            String approvalReason,
            String approvedContentHash,
            OffsetDateTime now
    ) {
        return create(proposalVersionId, companyMemberId, requesterMemberId,
                "APPROVED", approvalReason, approvedContentHash, now, now);
    }
}
