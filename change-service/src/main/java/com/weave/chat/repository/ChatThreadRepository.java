package com.weave.chat.repository;

import com.weave.chat.entity.ChatThread;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ChatThreadRepository extends JpaRepository<ChatThread, UUID> {
    Optional<ChatThread> findByChangeRequestIdAndCreatedBy(UUID changeRequestId, UUID createdBy);
}
