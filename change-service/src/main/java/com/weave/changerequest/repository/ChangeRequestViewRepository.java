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

    /**
     * 신규 조건 (cr: change_request, v: 이 구성원의 읽음 기록 LEFT JOIN).
     * 구성원이 된 뒤 등록되고 아직 열지 않았거나, 구성원이 된 뒤 들어온 메일 회신이 마지막으로 연 뒤에 요청 항목을 바꿨다.
     * 회신은 Agent 1이 내용을 보고 항목을 추가·수정·철회하고 item_changed_at을 남긴다 —
     * "감사합니다"처럼 항목 변화가 없는 회신·직접 추가한 원문(external_message_id 없음)은 알리지 않는다
     */
    String NEW_CONDITION = """
            ((v.viewed_at IS NULL AND cr.created_at > :since)
              OR EXISTS (SELECT 1 FROM request_source rs
                         WHERE rs.change_request_id = cr.change_request_id
                           AND rs.external_message_id IS NOT NULL
                           AND rs.created_at > :since
                           AND rs.item_changed_at IS NOT NULL
                           AND (v.viewed_at IS NULL OR rs.item_changed_at > v.viewed_at)))
            """;
    String FROM_OPEN = """
            FROM change_request cr
            LEFT JOIN change_request_view v
                   ON v.change_request_id = cr.change_request_id AND v.company_member_id = :memberId
            WHERE cr.deleted_at IS NULL
              AND cr.progress_status NOT IN (:closedStatuses)
            """;

    /** 읽음 기록. 이미 있으면 읽은 시각을 지금으로 바꾼다 (그 뒤에 온 회신만 다시 신규). 회신 원문 시각과 비교하므로 트랜잭션 시작 시각(now)이 아닌 실제 시각을 쓴다 */
    @Modifying
    @Query(value = """
            INSERT INTO change_request_view (change_request_view_id, change_request_id, company_member_id, viewed_at)
            VALUES (gen_random_uuid(), :changeRequestId, :memberId, clock_timestamp())
            ON CONFLICT (company_member_id, change_request_id) DO UPDATE SET viewed_at = clock_timestamp()
            """, nativeQuery = true)
    void markViewed(@Param("changeRequestId") UUID changeRequestId, @Param("memberId") UUID memberId);

    /** 접근 가능한 프로젝트의 끝나지 않은 요청 중 신규 수 */
    @Query(value = "SELECT count(*) " + FROM_OPEN + " AND cr.project_id IN (:projectIds) AND " + NEW_CONDITION, nativeQuery = true)
    long countNew(@Param("memberId") UUID memberId, @Param("projectIds") Collection<UUID> projectIds,
                  @Param("closedStatuses") Collection<String> closedStatuses, @Param("since") OffsetDateTime since);

    /** 접근 가능한 프로젝트별 신규 수 (신규가 없는 프로젝트는 행이 없다). 행: [project_id, count] */
    @Query(value = "SELECT cr.project_id, count(*) " + FROM_OPEN + " AND cr.project_id IN (:projectIds) AND " + NEW_CONDITION
            + " GROUP BY cr.project_id", nativeQuery = true)
    List<Object[]> countNewByProject(@Param("memberId") UUID memberId, @Param("projectIds") Collection<UUID> projectIds,
                                     @Param("closedStatuses") Collection<String> closedStatuses, @Param("since") OffsetDateTime since);

    /** 접근 가능한 프로젝트별 신규 문의·일정 수 (변경요청이 아닌 요청, RequestKindSql). 행: [project_id, count] */
    @Query(value = "SELECT cr.project_id, count(*) " + FROM_OPEN + " AND cr.project_id IN (:projectIds) AND " + NEW_CONDITION
            + " AND NOT " + RequestKindSql.IS_CHANGE + " GROUP BY cr.project_id", nativeQuery = true)
    List<Object[]> countNewInquiriesByProject(@Param("memberId") UUID memberId, @Param("projectIds") Collection<UUID> projectIds,
                                              @Param("closedStatuses") Collection<String> closedStatuses, @Param("since") OffsetDateTime since);

    /** 주어진 요청 중 신규인 요청 ID */
    @Query(value = "SELECT cr.change_request_id " + FROM_OPEN + " AND cr.change_request_id IN (:changeRequestIds) AND " + NEW_CONDITION, nativeQuery = true)
    List<UUID> findNewIds(@Param("memberId") UUID memberId, @Param("changeRequestIds") Collection<UUID> changeRequestIds,
                          @Param("closedStatuses") Collection<String> closedStatuses, @Param("since") OffsetDateTime since);
}
