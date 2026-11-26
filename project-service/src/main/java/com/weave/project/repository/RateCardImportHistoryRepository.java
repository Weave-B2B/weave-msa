package com.weave.project.repository;

import com.weave.project.entity.RateCardImportHistory;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RateCardImportHistoryRepository extends JpaRepository<RateCardImportHistory, UUID> {

    Optional<RateCardImportHistory> findByProjectIdAndOperationId(UUID projectId, String operationId);

    List<RateCardImportHistory> findByProjectIdAndNormalizedInputHashOrderByCreatedAtDesc(
            UUID projectId, String normalizedInputHash);

    List<RateCardImportHistory> findByProjectIdAndDocumentVersionIdOrderByCreatedAtDesc(
            UUID projectId, UUID documentVersionId);
}
