package com.weave.chat.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(
        name = "chat_thread",
        schema = "change",
        uniqueConstraints = @UniqueConstraint(name = "uk_chat_thread_cr_member", columnNames = {"change_request_id", "created_by"})
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatThread {

    @Id
    @Column(name = "thread_id", nullable = false)
    private UUID threadId;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "change_request_id", nullable = false)
    private UUID changeRequestId;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static ChatThread create(UUID projectId, UUID changeRequestId, UUID createdBy, OffsetDateTime now) {
        ChatThread thread = new ChatThread();
        thread.threadId = UUID.randomUUID();
        thread.projectId = projectId;
        thread.changeRequestId = changeRequestId;
        thread.createdBy = createdBy;
        thread.createdAt = now;
        thread.updatedAt = now;
        return thread;
    }

    public void touch(OffsetDateTime now) {
        this.updatedAt = now;
    }
}
