package com.weave.run.repository;

import com.weave.run.entity.RunResult;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RunResultRepository extends JpaRepository<RunResult, UUID> {

    Optional<RunResult> findByRunIdAndResultId(UUID runId, String resultId);

    boolean existsByRunIdAndResultId(UUID runId, String resultId);
}
