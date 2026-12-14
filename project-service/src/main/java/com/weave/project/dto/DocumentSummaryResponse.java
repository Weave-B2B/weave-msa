package com.weave.project.dto;

import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentCategory;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.DocumentSubtype;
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
        OffsetDateTime createdAt,
        /** 세부 유형 (#126) — 화면 분류 */
        DocumentSubtype documentSubtype,
        /** 세부 유형의 대분류·이름 (예: 과업·명세 / 화면설계서) */
        String subtypeGroup,
        String subtypeLabel,
        /** 버전 수 — 버전은 지우지 않아 최신 버전 번호와 같다 */
        int versionCount,
        /** 등록자 이름 (회사 구성원) */
        String createdByName,
        /** 동일 파일(SHA-256)로 등록된 프로젝트 내 다른 문서 목록 (정상본·실패본·기준선 포함 여부 구분용) */
        java.util.List<SameFileDocument> sameFileDocuments,
        /** 보관함 배지 (사용자별): 최근 7일 안에 올라와 내가 아직 보지 않은 최신 버전. 없으면 null */
        Badge badge
) {
    public enum Badge { NEW, NEW_VERSION }

    public DocumentSummaryResponse withBadge(Badge badge) {
        return new DocumentSummaryResponse(documentId, documentTitle, documentCode, documentType, category, latestVersion,
                includedInCurrentBaseline, createdAt, documentSubtype, subtypeGroup, subtypeLabel, versionCount,
                createdByName, sameFileDocuments, badge);
    }

    public static DocumentSummaryResponse of(Document d, DocumentVersion latest, boolean includedInCurrentBaseline) {
        return of(d, latest, includedInCurrentBaseline, null, java.util.List.of());
    }
    public static DocumentSummaryResponse of(Document d, DocumentVersion latest, boolean includedInCurrentBaseline,
                                             String createdByName) {
        return of(d, latest, includedInCurrentBaseline, createdByName, java.util.List.of());
    }
    public static DocumentSummaryResponse of(Document d, DocumentVersion latest, boolean includedInCurrentBaseline,
                                             String createdByName, java.util.List<SameFileDocument> sameFileDocuments) {
        DocumentSubtype subtype = d.getDocumentSubtype() != null ? d.getDocumentSubtype() : DocumentSubtype.defaultFor(d.getDocumentType());
        return new DocumentSummaryResponse(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentCode(),
                d.getDocumentType(), d.getDocumentType().category(),
                latest == null ? null : LatestVersion.from(latest), includedInCurrentBaseline, d.getCreatedAt(),
                subtype, subtype.group(), subtype.label(), latest == null ? 0 : latest.getDocumentVersionNo(),
                createdByName, sameFileDocuments == null ? java.util.List.of() : sameFileDocuments, null);
    }

    public record SameFileDocument(
            UUID documentId,
            String documentCode,
            String documentTitle,
            DocumentType documentType,
            Integer documentVersionNo,
            DocumentApprovalStatus documentApprovalStatus,
            ProcessingStatus processingStatus,
            boolean includedInCurrentBaseline
    ) {
    }

    public record LatestVersion(
            UUID documentVersionId,
            Integer documentVersionNo,
            DocumentApprovalStatus documentApprovalStatus,
            LocalDate documentEffectiveDate,
            ProcessingStatus processingStatus,
            /** 최신 버전의 원본 파일 이름 — 화면이 새 버전 파일 이름을 보여 줄 때 쓴다 */
            String originalFilename
    ) {
        static LatestVersion from(DocumentVersion v) {
            return new LatestVersion(v.getDocumentVersionId(), v.getDocumentVersionNo(),
                    v.getDocumentApprovalStatus(), v.getDocumentEffectiveDate(), v.getExtractionStatus(),
                    v.getFileObject() == null ? null : v.getFileObject().getOriginalFilename());
        }
    }
}
