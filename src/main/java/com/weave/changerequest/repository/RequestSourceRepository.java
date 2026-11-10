package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestSource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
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
}