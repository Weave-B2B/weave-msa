package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 자동 수집한 외부 메일 원문 (#111). 원문 본문은 가공하지 않고 저장한다.
 *
 * @param channel   request_channel 값 (예: GMAIL_AUTO)
 * @param messageId 외부 메시지 ID (중복 방지)
 * @param threadId  외부 스레드 ID (회신 연결)
 * @param attachmentFileObjectIds 문서함에 저장한 첨부파일 (원문 첨부로 연결)
 */
public record ExternalMailSource(
        String channel,
        String messageId,
        String threadId,
        String subject,
        String originalText,
        String requester,
        String recipient,
        OffsetDateTime receivedAt,
        List<UUID> attachmentFileObjectIds
) {
    public ExternalMailSource {
        attachmentFileObjectIds = attachmentFileObjectIds == null ? List.of() : List.copyOf(attachmentFileObjectIds);
    }
}
