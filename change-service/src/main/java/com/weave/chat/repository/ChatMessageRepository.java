package com.weave.chat.repository;

import com.weave.chat.entity.ChatMessage;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {
    List<ChatMessage> findByThreadIdOrderByCreatedAtAsc(UUID threadId);

    List<ChatMessage> findTop10ByThreadIdAndStatusOrderByCreatedAtDesc(UUID threadId, String status);

    Optional<ChatMessage> findByThreadIdAndClientMessageId(UUID threadId, String clientMessageId);

    Optional<ChatMessage> findByThreadIdAndReplyToMessageId(UUID threadId, UUID replyToMessageId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatMessage> findForUpdateByThreadIdAndReplyToMessageId(UUID threadId, UUID replyToMessageId);
}
