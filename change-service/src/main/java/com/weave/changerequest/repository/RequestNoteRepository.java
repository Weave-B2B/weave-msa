package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestNote;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RequestNoteRepository
        extends JpaRepository<RequestNote, UUID> {

    Page<RequestNote> findAllByChangeRequest_ChangeRequestId(
            UUID changeRequestId,
            Pageable pageable
    );
}