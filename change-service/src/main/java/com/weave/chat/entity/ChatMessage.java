package com.weave.chat.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "chat_message", schema = "change")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatMessage {

    @Id
    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "thread_id", nullable = false)
    private UUID threadId;

    @Column(name = "review_version_id")
    private UUID reviewVersionId;

    @Column(name = "baseline_id")
    private UUID baselineId;

    @Column(name = "role", nullable = false, length = 20)
    private String role;

    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "citations", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> citations;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "client_message_id", length = 100)
    private String clientMessageId;

    @Column(name = "reply_to_message_id")
    private UUID replyToMessageId;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public static ChatMessage userMessage(
            UUID threadId,
            UUID reviewVersionId,
            UUID baselineId,
            String content,
            String clientMessageId,
            OffsetDateTime createdAt
    ) {
        ChatMessage m = new ChatMessage();
        m.messageId = UUID.randomUUID();
        m.threadId = threadId;
        m.reviewVersionId = reviewVersionId;
        m.baselineId = baselineId;
        m.role = "USER";
        m.content = content;
        m.citations = List.of();
        m.metadata = Map.of();
        m.status = "COMPLETED";
        m.clientMessageId = (clientMessageId == null || clientMessageId.isBlank()) ? null : clientMessageId.trim();
        m.createdAt = createdAt;
        return m;
    }

    public static ChatMessage assistantMessage(
            UUID threadId,
            UUID replyToMessageId,
            UUID reviewVersionId,
            UUID baselineId,
            String content,
            List<Map<String, Object>> citations,
            Map<String, Object> metadata,
            String status,
            OffsetDateTime createdAt
    ) {
        ChatMessage m = new ChatMessage();
        m.messageId = UUID.randomUUID();
        m.threadId = threadId;
        m.replyToMessageId = replyToMessageId;
        m.reviewVersionId = reviewVersionId;
        m.baselineId = baselineId;
        m.role = "ASSISTANT";
        m.content = content;
        m.citations = citations == null ? List.of() : citations;
        m.metadata = metadata == null ? Map.of() : metadata;
        m.status = status;
        m.clientMessageId = null;
        m.createdAt = createdAt;
        return m;
    }

    public void markPending(UUID reviewVersionId, UUID baselineId, OffsetDateTime now) {
        this.reviewVersionId = reviewVersionId;
        this.baselineId = baselineId;
        this.status = "PENDING";
        this.content = "";
        this.citations = List.of();
        this.metadata = now == null ? Map.of() : Map.of("pendingStartedAt", now.toString());
    }

    public void markCompleted(
            UUID reviewVersionId,
            UUID baselineId,
            String content,
            List<Map<String, Object>> citations,
            Map<String, Object> metadata
    ) {
        this.reviewVersionId = reviewVersionId;
        this.baselineId = baselineId;
        this.content = content;
        this.citations = citations == null ? List.of() : citations;
        this.metadata = metadata == null ? Map.of() : metadata;
        this.status = "COMPLETED";
    }

    public void markFailed(String errorCode, String failureMessage) {
        this.status = "FAILED";
        this.content = failureMessage;
        this.citations = List.of();
        this.metadata = errorCode == null ? Map.of() : Map.of("errorCode", errorCode);
    }
}
