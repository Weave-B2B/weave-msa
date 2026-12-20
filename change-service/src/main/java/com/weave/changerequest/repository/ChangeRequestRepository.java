package com.weave.changerequest.repository;

import com.weave.changerequest.entity.ChangeRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChangeRequestRepository
        extends JpaRepository<ChangeRequest, UUID>,
        JpaSpecificationExecutor<ChangeRequest> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select cr from ChangeRequest cr
            where cr.changeRequestId = :changeRequestId
              and cr.projectId = :projectId
              and cr.deletedAt is null
            """)
    Optional<ChangeRequest> findForReviewCreation(
            @Param("projectId") UUID projectId,
            @Param("changeRequestId") UUID changeRequestId
    );

    /** 휴지통에 있는 요청 번호도 포함한다 (번호를 다시 쓰지 않는다) */
    @Query("select cr.crNumber from ChangeRequest cr where cr.projectId = :projectId")
    List<String> findCrNumbersByProjectId(@Param("projectId") UUID projectId);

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
              and cr.deletedAt is null
              and cr.progressStatus <> 'DISMISSED'
            group by cr.projectId
            """)
    List<ProjectCount> countByProjects(
            @Param("projectIds") Collection<UUID> projectIds,
            @Param("closedStatuses") Collection<String> closedStatuses
    );

    /** 프로젝트별 끝나지 않은 변경요청 수 (문의·일정 제외, RequestKindSql). 행: [project_id, count] */
    @Query(value = "SELECT cr.project_id, count(*) FROM change_request cr WHERE cr.project_id IN (:projectIds)"
            + " AND cr.deleted_at IS NULL AND cr.progress_status <> 'DISMISSED' AND cr.progress_status NOT IN (:closedStatuses)"
            + " AND " + RequestKindSql.IS_CHANGE + " GROUP BY cr.project_id", nativeQuery = true)
    List<Object[]> countOpenChangesByProjects(
            @Param("projectIds") Collection<UUID> projectIds,
            @Param("closedStatuses") Collection<String> closedStatuses
    );

    /** 주어진 요청 중 변경요청인 요청 ID (나머지는 문의·일정) */
    @Query(value = "SELECT cr.change_request_id FROM change_request cr WHERE cr.change_request_id IN (:changeRequestIds) AND "
            + RequestKindSql.IS_CHANGE, nativeQuery = true)
    List<UUID> findChangeIds(@Param("changeRequestIds") Collection<UUID> changeRequestIds);

    @Query("""
            select count(cr)
            from ChangeRequest cr
            join cr.reviewVersion review
            where review.baselineId = :baselineId
              and review.changeRequest = cr
              and review.projectId = cr.projectId
              and cr.progressStatus not in :closedStatuses
              and cr.deletedAt is null
            """)
    long countCurrentBaselineTargets(
            @Param("baselineId") UUID baselineId,
            @Param("closedStatuses") Collection<String> closedStatuses
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select cr
            from ChangeRequest cr
            join cr.reviewVersion review
            where cr.projectId = :projectId
              and review.baselineId = :baselineId
              and review.changeRequest = cr
              and review.projectId = cr.projectId
              and cr.progressStatus not in :closedStatuses
              and cr.deletedAt is null
            order by cr.changeRequestId
            """)
    List<ChangeRequest> findCurrentBaselineTargetsForUpdate(
            @Param("projectId") UUID projectId,
            @Param("baselineId") UUID baselineId,
            @Param("closedStatuses") Collection<String> closedStatuses
    );

    /** 휴지통에 없는 변경 요청 */
    @Query("select cr from ChangeRequest cr where cr.changeRequestId = :changeRequestId and cr.deletedAt is null")
    Optional<ChangeRequest> findActiveById(@Param("changeRequestId") UUID changeRequestId);

    /** 휴지통에 있는 변경 요청 (복원·완전 삭제용, 잠금) */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select cr from ChangeRequest cr
            where cr.changeRequestId = :changeRequestId
              and cr.projectId = :projectId
              and cr.deletedAt is not null
            """)
    Optional<ChangeRequest> findTrashedForUpdate(
            @Param("projectId") UUID projectId,
            @Param("changeRequestId") UUID changeRequestId
    );

    /** 휴지통 목록 — 최근 삭제 순 */
    @Query("select cr from ChangeRequest cr where cr.projectId = :projectId and cr.deletedAt is not null order by cr.deletedAt desc, cr.changeRequestId desc")
    List<ChangeRequest> findTrash(@Param("projectId") UUID projectId);

    interface ProjectCount {
        UUID getProjectId();
        Long getOpenCount();
        Long getTotalCount();
    }

    /** 판정 확정(최종 승인으로 검토 버전 동결)된 적이 있는지 */
    @Query("select count(r) > 0 from ReviewVersion r where r.changeRequest.changeRequestId = :changeRequestId and r.frozenAt is not null")
    boolean hasFrozenReview(@Param("changeRequestId") UUID changeRequestId);
}
