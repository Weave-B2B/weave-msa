package com.weave.project.dto;

import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.enums.ProcessingStatus;

import java.util.UUID;

/** A-12·A-13 응답 */
public record DocumentCreateResponse(
        UUID documentId,
        UUID documentVersionId,
        Integer documentVersionNo,
        ProcessingStatus processingStatus,
        UUID createdBaselineId
) {
    public static DocumentCreateResponse of(DocumentVersion v, UUID createdBaselineId) {
        return new DocumentCreateResponse(v.getDocument().getDocumentId(), v.getDocumentVersionId(),
                v.getDocumentVersionNo(), v.getExtractionStatus(), createdBaselineId);
    }
}
