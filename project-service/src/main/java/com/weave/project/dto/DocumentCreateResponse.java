package com.weave.project.dto;

import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.enums.ProcessingStatus;

import java.util.UUID;

/**
 * A-12·A-13 응답.
 *
 * @param createdBaselineId 이전 API 응답과의 호환을 위해 유지하며, 문서 등록 응답에서는 null
 */
public record DocumentCreateResponse(
        UUID documentId,
        String documentCode,
        UUID documentVersionId,
        Integer documentVersionNo,
        ProcessingStatus processingStatus,
        UUID createdBaselineId
) {
    public static DocumentCreateResponse of(DocumentVersion v, UUID createdBaselineId) {
        return new DocumentCreateResponse(v.getDocument().getDocumentId(), v.getDocument().getDocumentCode(),
                v.getDocumentVersionId(), v.getDocumentVersionNo(), v.getExtractionStatus(), createdBaselineId);
    }
}
