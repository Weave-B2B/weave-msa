package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestSource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RequestSourceRepository
        extends JpaRepository<RequestSource, UUID> {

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

    /** 같은 외부 스레드로 가장 먼저 수집된 원문 — 회신을 붙일 변경 요청을 찾는다 */
    Optional<RequestSource> findFirstByExternalThreadIdOrderByCreatedAtAsc(String externalThreadId);
}