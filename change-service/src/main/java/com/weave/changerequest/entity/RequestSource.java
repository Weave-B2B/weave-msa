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
            length = 64
    )
    private String sourceContentHash;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성자 회사 구성원 ID. 엔티티 관계로 매핑하지 않는다.
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    public static final int TITLE_MAX_LENGTH = 20;

    // 자동 수집 원문의 외부 메시지 ID(Gmail message id). 중복 수집 방지용, 수동 등록 원문은 null
    @Column(name = "external_message_id", length = 255, unique = true)
    private String externalMessageId;

    // 자동 수집 원문의 외부 스레드 ID(Gmail thread id). 회신을 기존 변경 요청에 붙일 때 사용
    @Column(name = "external_thread_id", length = 255)
    private String externalThreadId;

    // Agent 1이 만든 원문 요약. 원문(request_original_text)은 바꾸지 않고 요약만 갱신한다
    @Column(name = "summary", columnDefinition = "text")
    private String summary;

    @Column(name = "mail_masking_status", length = 16)
    private String mailMaskingStatus;

    @Column(name = "mail_masked_body", columnDefinition = "text")
    private String mailMaskedBody;

    public void recordMailMasking(String status, String body) {
        if (mailMaskingStatus != null) throw new IllegalStateException("Mail classification already recorded");
        mailMaskingStatus = switch (status == null ? "" : status) {
            case "MASKED", "CHECKED", "HELD", "OFF" -> status;
            default -> "UNKNOWN";
        };
        if ("MASKED".equals(status) && body != null && !body.equals(requestOriginalText)) {
            mailMaskedBody = body;
        }
    }

    // Agent 1이 만든 목록용 짧은 제목(공백 포함 20자). 메일 원제목은 ChangeRequest에 그대로 둔다
    @Column(name = "title", length = 20)
    private String title;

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

    /**
     * 자동 수집한 원문에 외부 메시지·스레드 ID를 한 번만 기록한다.
     * 이미 기록된 원문을 다른 메시지로 바꾸지 않는다 (원문 보존 원칙).
     */
    public void linkExternalMessage(String messageId, String threadId) {
        if (messageId == null || messageId.isBlank()) {
            throw new IllegalArgumentException("외부 메시지 ID가 비어 있습니다.");
        }
        if (this.externalMessageId != null) {
            throw new IllegalStateException("이미 외부 메시지가 연결된 원문입니다.");
        }
        this.externalMessageId = messageId;
        this.externalThreadId = threadId;
    }

    /** Agent 1 요약 갱신 (재분석하면 최신 요약으로 바뀐다). 빈 값은 저장하지 않는다 */
    public void updateSummary(String summary) {
        if (summary != null && !summary.isBlank()) {
            this.summary = summary.strip();
        }
    }

    /** Agent 1 제목 갱신 (재분석하면 최신 제목으로 바뀐다). 빈 값은 저장하지 않고, 20자를 넘으면 자른다 */
    public void updateTitle(String title) {
        if (title == null || title.isBlank()) {
            return;
        }
        String text = title.strip().replaceAll("\\s+", " ");
        this.title = text.length() > TITLE_MAX_LENGTH ? text.substring(0, TITLE_MAX_LENGTH).stripTrailing() : text;
    }
}
