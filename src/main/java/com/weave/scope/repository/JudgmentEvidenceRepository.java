package com.weave.scope.repository;

import com.weave.scope.entity.JudgmentEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JudgmentEvidenceRepository extends JpaRepository<JudgmentEvidence, UUID> {
}
