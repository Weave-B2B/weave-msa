package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestSource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RequestSourceRepository
        extends JpaRepository<RequestSource, UUID> {

    /** 회신 분석이 요청 항목을 바꿨다 (신규 변경 요청 알림). 읽음 시각과 비교하므로 실제 시각을 쓴다 */
    @Modifying
    @Query(value = "UPDATE request_source SET item_changed_at = clock_timestamp() WHERE request_source_id = :id", nativeQuery = true)
    void markItemChanged(@Param("id") UUID requestSourceId);

    @Query("""
            select s
            from RequestSource s
            where s.changeRequest.changeRequestId = :changeRequestId
            order by s.createdAt asc, s.requestSourceId asc
            """)
    List<RequestSource> findAllByChangeRequestId(
            @Param("changeRequestId") UUID changeRequestId
    );

    /** 같은 외부 메시지를 이미 수집했는지 (중복 push 방지) */
    boolean existsByExternalMessageId(String externalMessageId);

    /**
     * 같은 외부 스레드로 가장 나중에 수집된 원문 — 회신을 붙일 변경 요청을 찾는다.
     * 휴지통 요청은 빼서 지운 뒤 온 회신은 새 요청이 되고, 완료된 요청 뒤에 만든 새 요청이 있으면 그쪽에 붙는다
     */
    Optional<RequestSource> findFirstByExternalThreadIdAndChangeRequestDeletedAtIsNullOrderByCreatedAtDesc(String externalThreadId);

    /** 같은 외부 스레드의 원문 (최근 수집 순, 휴지통 요청 제외) — 새 요청의 이전 완료 요청을 찾는다 */
    List<RequestSource> findAllByExternalThreadIdAndChangeRequestDeletedAtIsNullOrderByCreatedAtDesc(String externalThreadId);

    /** 변경 요청별 원문 출처를 수집 순서대로 (목록의 AI 제목·출처는 첫 원문 기준, #115·#124) */
    @Query("""
            select s.changeRequest.changeRequestId as changeRequestId, s.title as title,
                   s.requester as requester, s.requestChannel as channel, s.receivedAt as receivedAt, s.summary as summary
            from RequestSource s
            where s.changeRequest.changeRequestId in :changeRequestIds
            order by s.createdAt asc, s.requestSourceId asc
            """)
    List<ListSource> findListSources(@Param("changeRequestIds") Collection<UUID> changeRequestIds);

    interface ListSource {
        UUID getChangeRequestId();
        String getTitle();
        String getRequester();
        String getChannel();
        OffsetDateTime getReceivedAt();
        String getSummary();
    }
}
