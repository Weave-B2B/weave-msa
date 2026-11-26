package com.weave.agreement.repository;

import com.weave.agreement.entity.ProposalVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface ProposalVersionRepository extends JpaRepository<ProposalVersion, UUID> {
    List<ProposalVersion> findByReviewVersionIdOrderByProposalVersionNoDesc(UUID reviewVersionId);
    Optional<ProposalVersion> findFirstByReviewVersionIdOrderByProposalVersionNoDesc(UUID reviewVersionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ProposalVersion> findWithLockByProposalVersionId(UUID proposalVersionId);
}
