package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RequestAttachmentRepository
        extends JpaRepository<RequestAttachment, UUID> {

    @Query("""
            select a
            from RequestAttachment a
            join fetch a.requestSource s
            where s.changeRequest.changeRequestId = :changeRequestId
            order by a.requestAttachmentId asc
            """)
    List<RequestAttachment> findAllByChangeRequestId(
            @Param("changeRequestId") UUID changeRequestId
    );
}