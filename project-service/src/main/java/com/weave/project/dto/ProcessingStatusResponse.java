package com.weave.project.dto;

import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.enums.ProcessingFailedStage;
import com.weave.project.entity.enums.ProcessingStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A-20 색인 상태 / DEV-01 응답 */
public record ProcessingStatusResponse(
        UUID documentVersionId,
        ProcessingStatus processingStatus,
        ProcessingFailedStage failedStage,
        String errorCode,
        String errorMessage,
        Boolean retryable,
        String extractionVersion,
        Integer sectionCount,
        OffsetDateTime requestedAt,
        OffsetDateTime completedAt
) {
    public static ProcessingStatusResponse from(DocumentVersion v) {
        return new ProcessingStatusResponse(v.getDocumentVersionId(), v.getExtractionStatus(),
                v.getExtractionFailedStage(), v.getExtractionErrorCode(), v.getExtractionError(),
                v.getExtractionRetryable(), v.getExtractionVersion(), v.getSectionCount(),
                v.getExtractionRequestedAt(), v.getExtractionCompletedAt());
    }
}
