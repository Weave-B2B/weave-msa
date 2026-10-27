package com.weave.scope.repository;

import com.weave.scope.entity.ItemEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ItemEvidenceRepository extends JpaRepository<ItemEvidence, UUID> {
}
