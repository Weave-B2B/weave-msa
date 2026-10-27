package com.weave.agreement.repository;

import com.weave.agreement.entity.ProposalVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProposalVersionRepository extends JpaRepository<ProposalVersion, UUID> {
}
