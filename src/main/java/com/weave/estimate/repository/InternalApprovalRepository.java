package com.weave.estimate.repository;

import com.weave.estimate.entity.InternalApproval;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Collection;
import java.util.List;

public interface InternalApprovalRepository extends JpaRepository<InternalApproval, UUID> {
    List<InternalApproval> findByProposalVersionIdIn(Collection<UUID> proposalVersionIds);
    @org.springframework.data.jpa.repository.Query(value = "SELECT * FROM internal_approval WHERE proposal_version_id = :id "
            + "ORDER BY CASE WHEN internal_approval_status = 'APPROVED' THEN 0 ELSE 1 END, requested_at DESC, internal_approval_id DESC LIMIT 1", nativeQuery = true)
    java.util.Optional<InternalApproval> findByProposalVersionId(@org.springframework.data.repository.query.Param("id") UUID proposalVersionId);
    boolean existsByProposalVersionId(UUID proposalVersionId);
}
