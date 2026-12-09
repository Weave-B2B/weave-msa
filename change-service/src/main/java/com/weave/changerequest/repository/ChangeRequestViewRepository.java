package com.weave.changerequest.repository;

import com.weave.changerequest.entity.ChangeRequestView;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ChangeRequestViewRepository extends JpaRepository<ChangeRequestView, UUID> {

    /** 읽음 기록 (이미 있으면 그대로 둔다) */
    @Modifying
    @Query(value = """
            INSERT INTO change_request_view (change_request_view_id, change_request_id, company_member_id, viewed_at)
            VALUES (gen_random_uuid(), :changeRequestId, :memberId, now())
            ON CONFLICT (company_member_id, change_request_id) DO NOTHING
            """, nativeQuery = true)
    void markViewed(@Param("changeRequestId") UUID changeRequestId, @Param("memberId") UUID memberId);

    /** 목록 요청 중 이 구성원이 연 요청 */
    @Query("select v.changeRequestId from ChangeRequestView v where v.companyMemberId = :memberId and v.changeRequestId in :changeRequestIds")
    List<UUID> findViewedIds(@Param("memberId") UUID memberId, @Param("changeRequestIds") Collection<UUID> changeRequestIds);

    /** 신규 요청 수: 접근 가능한 프로젝트의 끝나지 않은 요청 중 구성원이 된 뒤 등록되고 아직 열지 않은 것 */
    @Query(value = """
            SELECT count(*) FROM change_request cr
            WHERE cr.project_id IN (:projectIds)
              AND cr.deleted_at IS NULL
              AND cr.progress_status NOT IN (:closedStatuses)
              AND cr.created_at > :since
              AND NOT EXISTS (SELECT 1 FROM change_request_view v
                              WHERE v.change_request_id = cr.change_request_id AND v.company_member_id = :memberId)
            """, nativeQuery = true)
    long countNew(@Param("memberId") UUID memberId, @Param("projectIds") Collection<UUID> projectIds,
                  @Param("closedStatuses") Collection<String> closedStatuses, @Param("since") OffsetDateTime since);
}
