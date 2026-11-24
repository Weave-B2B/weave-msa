package com.weave.changerequest.repository;

import com.weave.changerequest.entity.QuestionAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.UUID;

public interface QuestionAnswerRepository extends JpaRepository<QuestionAnswer, UUID> {

    @Query("""
            select q from QuestionAnswer q
            left join fetch q.requestItem item
            where q.reviewVersion.reviewVersionId = :reviewVersionId
              and q.retiredAt is null
              and (q.requestItem is null or item.retiredAt is null)
            order by q.createdAt asc, q.questionAnswerId asc
            """)
    List<QuestionAnswer> findAllForReview(@Param("reviewVersionId") UUID reviewVersionId);

    @Query("""
            select q from QuestionAnswer q
            left join fetch q.requestItem
            where q.reviewVersion.reviewVersionId = :reviewVersionId
            order by q.createdAt asc, q.questionAnswerId asc
            """)
    List<QuestionAnswer> findHistoryForReview(@Param("reviewVersionId") UUID reviewVersionId);
}
