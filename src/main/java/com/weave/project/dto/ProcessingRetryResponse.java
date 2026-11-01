package com.weave.project.dto;

import com.weave.project.entity.enums.ProcessingStatus;

import java.util.UUID;

/** A-21 응답 */
public record ProcessingRetryResponse(UUID documentVersionId, ProcessingStatus processingStatus, UUID requestId) {
}
