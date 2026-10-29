package com.weave.agreement.repository;

import com.weave.agreement.entity.ResponseEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Collection;
import java.util.List;

public interface ResponseEvidenceRepository extends JpaRepository<ResponseEvidence, UUID> {
    List<ResponseEvidence> findByCustomerResponseCustomerResponseIdIn(Collection<UUID> responseIds);
}
