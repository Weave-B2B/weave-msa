package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * request_source — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "request_source")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RequestSource {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "request_source_id", nullable = false, updatable = false)
    private UUID requestSourceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "change_request_id", nullable = false)
    private ChangeRequest changeRequest;

    @Column(name = "request_original_text", nullable = false, columnDefinition = "text")
    private String requestOriginalText;

    @Column(name = "requester", length = 500)
    private String requester;

    @Column(name = "request_recipient", length = 500)
    private String requestRecipient;

    @Column(name = "request_channel", nullable = false, length = 30)
    private String requestChannel;

    @Column(name = "received_at", nullable = false)
    private OffsetDateTime receivedAt;

    @Column(name = "source_content_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String sourceContentHash;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
}
