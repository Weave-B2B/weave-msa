package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;

import java.util.List;
import java.util.UUID;

/** A-15 현재 기준선 — 기준선이 없으면 currentBaseline: null, 모든 문서가 excludedDocuments */
public record CurrentBaselineResponse(
        BaselineDetailResponse currentBaseline,
        List<ExcludedDocument> excludedDocuments
) {
    public record ExcludedDocument(
            UUID documentId,
            String documentTitle,
            String documentCode,
            DocumentType documentType,
            UUID latestDocumentVersionId,
            Integer latestDocumentVersionNo,
            DocumentApprovalStatus documentApprovalStatus
    ) {
    }
}
