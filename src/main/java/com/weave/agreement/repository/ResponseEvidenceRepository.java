package com.weave.agreement.repository;

import com.weave.agreement.entity.ResponseEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ResponseEvidenceRepository extends JpaRepository<ResponseEvidence, UUID> {
}
