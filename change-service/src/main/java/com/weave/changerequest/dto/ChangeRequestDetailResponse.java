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
        OffsetDateTime createdAt,
        UUID createdBy,
        List<SourceResponse> sources
) {

    public record SourceResponse(
            UUID requestSourceId,
            String originalText,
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
