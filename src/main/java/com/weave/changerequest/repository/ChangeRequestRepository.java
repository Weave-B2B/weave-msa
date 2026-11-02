package com.weave.changerequest.repository;

import com.weave.changerequest.entity.ChangeRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ChangeRequestRepository
        extends JpaRepository<ChangeRequest, UUID>,
        JpaSpecificationExecutor<ChangeRequest> {

    @Override
    @EntityGraph(attributePaths = "reviewVersion")
    Page<ChangeRequest> findAll(Specification<ChangeRequest> specification, Pageable pageable);

    @Query("""
            select cr.projectId as projectId,
                   sum(case when cr.progressStatus not in :closedStatuses
                            then 1L else 0L end) as openCount,
                   count(cr) as totalCount
            from ChangeRequest cr
            where cr.projectId in :projectIds
            group by cr.projectId
            """)
    List<ProjectCount> countByProjects(
            @Param("projectIds") Collection<UUID> projectIds,
            @Param("closedStatuses") Collection<String> closedStatuses
    );

    @Query("""
            select count(cr)
            from ChangeRequest cr
            join cr.reviewVersion review
            where review.baselineId = :baselineId
              and review.changeRequest = cr
              and review.projectId = cr.projectId
              and cr.progressStatus not in :closedStatuses
            """)
    long countCurrentBaselineTargets(
            @Param("baselineId") UUID baselineId,
            @Param("closedStatuses") Collection<String> closedStatuses
    );

    interface ProjectCount {
        UUID getProjectId();
        Long getOpenCount();
        Long getTotalCount();
    }
}
