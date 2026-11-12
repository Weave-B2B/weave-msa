package com.weave.estimate.repository;

import com.weave.estimate.entity.InternalApproval;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Collection;
import java.util.List;

public interface InternalApprovalRepository extends JpaRepository<InternalApproval, UUID> {
    List<InternalApproval> findByProposalVersionIdIn(Collection<UUID> proposalVersionIds);
    java.util.Optional<InternalApproval> findByProposalVersionId(UUID proposalVersionId);
    boolean existsByProposalVersionId(UUID proposalVersionId);
}
