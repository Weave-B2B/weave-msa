package com.weave.scope.repository;

import com.weave.scope.entity.ItemEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ItemEvidenceRepository extends JpaRepository<ItemEvidence, UUID> {

    // 같은 항목·같은 청크의 제외되지 않은 근거가 있는지 (AI·수동 출처 무관)
    boolean existsByRequestItemIdAndDocumentChunkIdAndExcludedAtIsNull(UUID requestItemId, UUID documentChunkId);
}
