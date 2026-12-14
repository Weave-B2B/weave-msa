package com.weave.project.repository;

import com.weave.project.entity.ProjectScheduleItem;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectScheduleItemRepository extends JpaRepository<ProjectScheduleItem, UUID> {
    List<ProjectScheduleItem> findByProjectIdOrderByStartDateAscEndDateAscCreatedAtAsc(UUID projectId);

    Optional<ProjectScheduleItem> findByScheduleItemIdAndProjectId(UUID scheduleItemId, UUID projectId);

    long countByProjectId(UUID projectId);
}
