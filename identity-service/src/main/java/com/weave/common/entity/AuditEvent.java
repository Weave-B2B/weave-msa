package com.weave.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** G-01/G-02: CN이 기록하는 주요 변경 행위의 감사 이벤트. */
@Entity
@Table(name = "audit_event")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "audit_event_id", nullable = false, updatable = false)
    private UUID auditEventId;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(name = "actor_company_member_id")
    private UUID actorCompanyMemberId;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "project_id")
    private UUID projectId;

    @Column(name = "action", nullable = false, length = 100)
    private String action;

    @Column(name = "target_type", nullable = false, length = 50)
    private String targetType;

    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", nullable = false, columnDefinition = "jsonb")
    private String details;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    public static AuditEvent create(UUID actorUserId, UUID actorCompanyMemberId, UUID companyId,
                                    UUID projectId, String action, String targetType,
                                    UUID targetId, String details, OffsetDateTime occurredAt) {
        AuditEvent event = new AuditEvent();
        event.actorUserId = actorUserId;
        event.actorCompanyMemberId = actorCompanyMemberId;
        event.companyId = companyId;
        event.projectId = projectId;
        event.action = action;
        event.targetType = targetType;
        event.targetId = targetId;
        event.details = details == null || details.isBlank() ? "{}" : details;
        event.occurredAt = occurredAt;
        return event;
    }
}
