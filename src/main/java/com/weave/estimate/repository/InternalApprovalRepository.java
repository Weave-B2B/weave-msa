package com.weave.estimate.repository;

import com.weave.estimate.entity.InternalApproval;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface InternalApprovalRepository extends JpaRepository<InternalApproval, UUID> {
}
