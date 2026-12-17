package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ChangeRequestDetailResponse(
        UUID changeRequestId,
        UUID projectId,
        UUID assigneeMemberId,
        UUID reviewVersionId,
        String crNumber,
        String title,
        String priority,
        String progressStatus,
        Boolean needsReanalysis,
        // 메일 자동 수집 CR의 AI 분석 자동 시작 실패 사유 (#90). 없으면 null
        String autoStartFailureReason,
        OffsetDateTime createdAt,
        UUID createdBy,
        List<SourceResponse> sources,
        ChangeRequestListResponse.IntakeResponse intake
) {

    public record SourceResponse(
            UUID requestSourceId,
            String originalText,
            String mailMaskingStatus,
            String mailMaskedBody,
            // Agent 1이 만든 원문 요약(1~3문장, #115). 분석 전이면 null
            String summary,
            String requester,
            String recipient,
            String channel,
            OffsetDateTime receivedAt,
            OffsetDateTime createdAt,
            UUID createdBy,
            List<UUID> fileObjectIds,
            List<AttachmentResponse> attachments
    ) {
    }
    public record AttachmentResponse(
            UUID fileObjectId,
            String fileName,
            Long fileSize,
            String contentType
    ) {
    }
}
