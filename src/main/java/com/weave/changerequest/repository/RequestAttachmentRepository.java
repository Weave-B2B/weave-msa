package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RequestAttachmentRepository extends JpaRepository<RequestAttachment, UUID> {
}
