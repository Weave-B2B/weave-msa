package com.weave.changerequest.repository;

import com.weave.changerequest.entity.ReviewVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReviewVersionRepository
        extends JpaRepository<ReviewVersion, UUID> {

    @Query("""
            select v
            from ReviewVersion v
            join v.changeRequest cr
            where v.reviewVersionId = :reviewVersionId
              and cr.changeRequestId = :changeRequestId
              and cr.projectId = :projectId
              and v.projectId = :projectId
            """)
    Optional<ReviewVersion> findForDetail(
            @Param("projectId") UUID projectId,
            @Param("changeRequestId") UUID changeRequestId,
            @Param("reviewVersionId") UUID reviewVersionId
    );

    @Query("""
            select v
            from ReviewVersion v
            join fetch v.changeRequest
            where v.reviewVersionId = :reviewVersionId
            """)
    Optional<ReviewVersion> findWithChangeRequest(
            @Param("reviewVersionId") UUID reviewVersionId
    );

    @Query("""
            select v
            from ReviewVersion v
            join fetch v.changeRequest
            where v.changeRequest.changeRequestId = :changeRequestId
            order by v.reviewVersionNo desc, v.createdAt desc, v.reviewVersionId desc
            """)
    List<ReviewVersion> findAllForChangeRequest(
            @Param("changeRequestId") UUID changeRequestId
    );

    @Query("""
            select coalesce(max(v.reviewVersionNo), 0)
            from ReviewVersion v
            where v.changeRequest.changeRequestId = :changeRequestId
            """)
    int findMaxVersionNo(@Param("changeRequestId") UUID changeRequestId);

    @Query("""
            select (count(v) > 0)
            from ReviewVersion v
            where v.changeRequest.changeRequestId = :changeRequestId
              and v.frozenAt is not null
              and v.reviewVersionNo > :reviewVersionNo
            """)
    boolean existsNewerFrozenVersion(
            @Param("changeRequestId") UUID changeRequestId,
            @Param("reviewVersionNo") int reviewVersionNo
    );

    /** 기준선 삭제 판단용: 이 기준선들 중 판단 검토 근거로 쓰인 것 */
    @org.springframework.data.jpa.repository.Query("select distinct r.baselineId from ReviewVersion r where r.baselineId in :ids")
    java.util.List<java.util.UUID> findUsedBaselineIds(@org.springframework.data.repository.query.Param("ids") java.util.Collection<java.util.UUID> ids);
}
