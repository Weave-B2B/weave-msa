package com.weave.run.repository;

import com.weave.run.entity.RunInput;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RunInputRepository extends JpaRepository<RunInput, UUID> {

    Optional<RunInput> findFirstByRunIdAndKindOrderByInputRevisionDesc(UUID runId, String kind);
}
