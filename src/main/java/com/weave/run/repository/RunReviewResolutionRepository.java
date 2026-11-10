package com.weave.run.repository;

import com.weave.run.entity.RunReviewResolution;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RunReviewResolutionRepository extends JpaRepository<RunReviewResolution, UUID> {

    List<RunReviewResolution> findByRunIdOrderByCreatedAtAsc(UUID runId);
}
