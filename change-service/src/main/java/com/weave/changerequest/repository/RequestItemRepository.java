package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RequestItemRepository
        extends JpaRepository<RequestItem, UUID> {

    @Query("""
            select i
            from RequestItem i
            left join fetch i.requestSource
            where i.reviewVersion.reviewVersionId = :reviewVersionId
              and i.retiredAt is null
            order by i.createdAt asc, i.requestItemId asc
            """)
    List<RequestItem> findAllForReview(
            @Param("reviewVersionId") UUID reviewVersionId
    );

    @Query("""
            select count(i) from RequestItem i
            where i.reviewVersion.reviewVersionId = :reviewVersionId
              and i.requestItemId in :ids
              and i.retiredAt is null
            """)
    long countByReviewVersionReviewVersionIdAndRequestItemIdIn(
            @Param("reviewVersionId") UUID reviewVersionId,
            @Param("ids") Collection<UUID> ids
    );

    @Query("""
            select i
            from RequestItem i
            join fetch i.reviewVersion v
            join fetch v.changeRequest
            where i.requestItemId = :requestItemId
            """)
    Optional<RequestItem> findForContext(
            @Param("requestItemId") UUID requestItemId
    );

    @Query("""
            select i.requestItemId
            from RequestItem i
            where i.reviewVersion.reviewVersionId = :reviewVersionId
              and i.retiredAt is null
            order by i.createdAt asc, i.requestItemId asc
            """)
    List<UUID> findIdsForReview(
            @Param("reviewVersionId") UUID reviewVersionId
    );

    @Query("""
            select i.reviewVersion.reviewVersionId as reviewVersionId,
                   i.requestItemId as requestItemId,
                   i.content as content,
                   i.itemType as itemType
            from RequestItem i
            where i.reviewVersion.reviewVersionId in :reviewVersionIds
              and i.retiredAt is null
            order by i.createdAt asc, i.requestItemId asc
            """)
    List<ReviewItemId> findIdsForReviews(
            @Param("reviewVersionIds") Collection<UUID> reviewVersionIds
    );

    @Query("""
            select i from RequestItem i
            left join fetch i.requestSource
            where i.reviewVersion.reviewVersionId = :reviewVersionId
            order by i.createdAt asc, i.requestItemId asc
            """)
    List<RequestItem> findHistoryForReview(@Param("reviewVersionId") UUID reviewVersionId);

    interface ReviewItemId {
        UUID getReviewVersionId();
        UUID getRequestItemId();
        // 항목 내용 (목록 카드 R1~ 행)
        String getContent();
        // 항목 유형 (AI 항목 번호 짝짓기)
        String getItemType();
    }
}
