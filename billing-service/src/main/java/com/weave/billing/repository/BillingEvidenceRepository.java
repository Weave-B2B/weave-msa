package com.weave.billing.repository;

import com.weave.billing.entity.BillingEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface BillingEvidenceRepository extends JpaRepository<BillingEvidence, UUID> {
}
