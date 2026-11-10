package com.weave.billing.repository;

import com.weave.billing.entity.AcceptanceEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;

public interface AcceptanceEvidenceRepository extends JpaRepository<AcceptanceEvidence, UUID> {
    List<AcceptanceEvidence> findByAcceptanceRecordAcceptanceRecordId(UUID acceptanceRecordId);
}
