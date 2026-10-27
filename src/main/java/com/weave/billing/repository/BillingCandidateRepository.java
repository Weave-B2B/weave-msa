package com.weave.billing.repository;

import com.weave.billing.entity.BillingCandidate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface BillingCandidateRepository extends JpaRepository<BillingCandidate, UUID> {
}
