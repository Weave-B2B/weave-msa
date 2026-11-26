package com.weave.project.dto;

import java.util.UUID;

/**
 * 문서 색인 요청 이벤트 (A-MQ-01). 문서 버전 등록·재시도 트랜잭션이 커밋된 뒤 처리된다.
 * 지금은 로그만 남기고, SQS 연동 시 이 이벤트를 받아 AI 서버 큐로 보낸다.
 */
public record DocumentIngestRequestedEvent(
        UUID requestId,
        UUID companyId,
        UUID projectId,
        UUID documentId,
        UUID documentVersionId,
        UUID fileObjectId,
        String objectKey,
        String mimeType
) {
}
