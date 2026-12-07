package com.weave.mail.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * mail_sender_rule — 수집 대상 발신자와 프로젝트 매핑 (#111).
 * 이 규칙에 있는 발신자에게서 온 메일만 변경 요청 원문으로 저장한다.
 */
@Entity
@Table(name = "mail_sender_rule",
        uniqueConstraints = @UniqueConstraint(name = "uk_mail_sender_rule",
                columnNames = {"mail_connection_id", "sender_email"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MailSenderRule {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "mail_sender_rule_id", nullable = false, updatable = false)
    private UUID mailSenderRuleId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "mail_connection_id", nullable = false, updatable = false)
    private MailConnection mailConnection;

    // 메일을 등록할 프로젝트 ID. 다른 파트 엔티티이므로 ID만 보관한다.
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "sender_email", nullable = false, length = 320)
    private String senderEmail;

    @Column(name = "enabled", nullable = false)
    private Boolean enabled;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    public static MailSenderRule create(MailConnection connection, UUID projectId, String senderEmail,
                                        UUID createdBy, OffsetDateTime now) {
        MailSenderRule rule = new MailSenderRule();
        rule.mailConnection = connection;
        rule.projectId = projectId;
        rule.senderEmail = MailConnection.normalize(senderEmail);
        rule.enabled = true;
        rule.createdAt = now;
        rule.createdBy = createdBy;
        return rule;
    }

    public void enable() {
        this.enabled = true;
    }

    public void disable() {
        this.enabled = false;
    }

    /** 수집을 중지한 규칙만 다른 프로젝트로 옮기고 다시 켠다. 이미 수집한 메일은 기존 프로젝트에 남는다 */
    public void reassign(UUID projectId) {
        if (Boolean.TRUE.equals(this.enabled)) {
            throw new IllegalStateException("수집 중인 발신자는 프로젝트를 옮길 수 없습니다.");
        }
        this.projectId = projectId;
        this.enabled = true;
    }
}
