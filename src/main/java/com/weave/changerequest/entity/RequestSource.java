package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

//request_source — B파트 소유 (ERD v0.6)

//등록한 원문은 보존하고, 추가 원문은 새 레코드로 등록.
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

    @Column(
            name = "request_original_text",
            nullable = false,
            updatable = false,
            columnDefinition = "text"
    )
    private String requestOriginalText;

    @Column(name = "requester", length = 500)
    private String requester;

    @Column(name = "request_recipient", length = 500)
    private String requestRecipient;

    @Column(name = "request_channel", nullable = false, length = 30)
    private String requestChannel;

    @Column(name = "received_at", nullable = false)
    private OffsetDateTime receivedAt;

    @Column(
            name = "source_content_hash",
            nullable = false,
            updatable = false,
            length = 64,
            columnDefinition = "char(64)"
    )
    private String sourceContentHash;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성자 회사 구성원 ID. 엔티티 관계로 매핑하지 않는다.
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    //원문을 가공하지 않고 저장할 객체를 생성한다.
    //sourceContentHash는 originalText의 UTF-8 바이트를 기준으로 계산한 SHA-256 해시를 전달.

    public static RequestSource create(
            ChangeRequest changeRequest,
            String originalText,
            String requester,
            String recipient,
            String channel,
            OffsetDateTime receivedAt,
            String sourceContentHash,
            OffsetDateTime createdAt,
            UUID createdBy
    ) {
        RequestSource source = new RequestSource();
        source.changeRequest = changeRequest;
        source.requestOriginalText = originalText;
        source.requester = requester;
        source.requestRecipient = recipient;
        source.requestChannel = channel;
        source.receivedAt = receivedAt;
        source.sourceContentHash = sourceContentHash;
        source.createdAt = createdAt;
        source.createdBy = createdBy;

        return source;
    }
}