package com.weave.project.dto;

import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.ProcessingStatus;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** A-14 버전 이력 항목 / A-34 응답 */
public record DocumentVersionResponse(
        UUID documentVersionId,
        Integer documentVersionNo,
        UUID fileObjectId,
        String originalFilename,
        DocumentApprovalStatus documentApprovalStatus,
        LocalDate documentEffectiveDate,
        ProcessingStatus processingStatus,
        String extractionVersion,
        List<Integer> includedBaselineVersionNos,
        OffsetDateTime createdAt,
        UUID createdBy,
        /** 등록·변경 메모 (#126) */
        String versionNote,
        /** 등록자 이름 (#126) */
        String createdByName
) {
    public static DocumentVersionResponse of(DocumentVersion v, List<Integer> includedBaselineVersionNos) {
        return of(v, includedBaselineVersionNos, null);
    }
    public static DocumentVersionResponse of(DocumentVersion v, List<Integer> includedBaselineVersionNos, String createdByName) {
        return new DocumentVersionResponse(v.getDocumentVersionId(), v.getDocumentVersionNo(),
                v.getFileObject().getFileObjectId(), v.getFileObject().getOriginalFilename(),
                v.getDocumentApprovalStatus(), v.getDocumentEffectiveDate(), v.getExtractionStatus(),
                v.getExtractionVersion(), includedBaselineVersionNos, v.getCreatedAt(), v.getCreatedBy(),
                v.getVersionNote(), createdByName);
    }
}
