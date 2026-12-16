package com.weave.run.repository;

import com.weave.run.entity.RunResult;
import com.weave.run.entity.ResultExecutionStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RunResultRepository extends JpaRepository<RunResult, UUID> {

    java.util.List<RunResult> findTop20ByRunIdAndExecutionStatusOrderByCreatedAtDesc(UUID runId, ResultExecutionStatus status);

    Optional<RunResult> findByRunIdAndResultId(UUID runId, String resultId);

    Optional<RunResult> findFirstByRunIdAndExecutionStatusOrderByCreatedAtDesc(UUID runId, ResultExecutionStatus status);

    boolean existsByRunIdAndResultId(UUID runId, String resultId);
}
