package com.weave.project.dto;

import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentCategory;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.ProcessingStatus;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A-11 문서 목록 항목 */
public record DocumentSummaryResponse(
        UUID documentId,
        String documentTitle,
        /** 문서 코드 (예: CTR-001). 화면에는 버전과 함께 CTR-001-v1 */
        String documentCode,
        DocumentType documentType,
        /** 화면 분류 탭 */
        DocumentCategory category,
        LatestVersion latestVersion,
        boolean includedInCurrentBaseline,
        OffsetDateTime createdAt
) {
    public static DocumentSummaryResponse of(Document d, DocumentVersion latest, boolean includedInCurrentBaseline) {
        return new DocumentSummaryResponse(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentCode(),
                d.getDocumentType(), d.getDocumentType().category(),
                latest == null ? null : LatestVersion.from(latest), includedInCurrentBaseline, d.getCreatedAt());
    }

    public record LatestVersion(
            UUID documentVersionId,
            Integer documentVersionNo,
            DocumentApprovalStatus documentApprovalStatus,
            LocalDate documentEffectiveDate,
            ProcessingStatus processingStatus
    ) {
        static LatestVersion from(DocumentVersion v) {
            return new LatestVersion(v.getDocumentVersionId(), v.getDocumentVersionNo(),
                    v.getDocumentApprovalStatus(), v.getDocumentEffectiveDate(), v.getExtractionStatus());
        }
    }
}
