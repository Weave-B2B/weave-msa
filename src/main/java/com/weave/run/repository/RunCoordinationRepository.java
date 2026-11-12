package com.weave.run.repository;

import com.weave.run.entity.RunCoordination;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RunCoordinationRepository extends JpaRepository<RunCoordination, UUID> {

    Optional<RunCoordination> findByRunId(UUID runId);
}
