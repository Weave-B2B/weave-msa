package com.weave.run.repository;

import com.weave.run.entity.RunOperation;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RunOperationRepository extends JpaRepository<RunOperation, UUID> {

    Optional<RunOperation> findByRunIdAndOperationId(UUID runId, String operationId);
}
