package com.weave.project.repository;

import com.weave.project.entity.ProjectMarginBasis;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectMarginBasisRepository extends JpaRepository<ProjectMarginBasis, Long> {
    Optional<ProjectMarginBasis> findFirstByProjectIdOrderByRevisionDesc(UUID projectId);
}
