package com.weave.project.dto;

import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentVersion;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * AI Server 내부 조회 — 기준선의 문서 버전과 AI 색인 청크 원문 (Agent2 근거 검색·인용 검증용).
 * currentBaselineId는 같은 프로젝트의 현재(ACTIVE) 기준선. 요청한 기준선이 대체됐으면 다른 값이 온다.
 */
public record InternalBaselineChunksResponse(
        UUID baselineId,
        UUID projectId,
        Integer baselineVersionNo,
        String baselineStatus,
        LocalDate baselineEffectiveDate,
        UUID currentBaselineId,
        List<Document> documents,
        List<Chunk> chunks
) {
    public record Document(
            UUID documentVersionId,
            UUID documentId,
            String documentCode,
            String documentType,
            String documentTitle,
            Integer documentVersionNo,
            String approvalStatus,
            LocalDate effectiveDate,
            String judgmentRole,
            String extractionStatus,
            String extractionVersion
    ) {
        public static Document from(BaselineDocument bd) {
            DocumentVersion v = bd.getDocumentVersion();
            var d = v.getDocument();
            return new Document(v.getDocumentVersionId(), d.getDocumentId(), d.getDocumentCode(),
                    d.getDocumentType().name(), d.getDocumentTitle(), v.getDocumentVersionNo(),
                    v.getDocumentApprovalStatus().name(), v.getDocumentEffectiveDate(), bd.getJudgmentRole().name(),
                    v.getExtractionStatus().name(), v.getExtractionVersion());
        }
    }

    public record Chunk(
            UUID documentChunkId,
            UUID documentVersionId,
            String sectionId,
            String heading,
            String chunkText,
            Integer pageStart,
            Integer pageEnd,
            Integer lineStart,
            Integer lineEnd,
            Integer startOffset,
            Integer endOffset,
            String extractionVersion
    ) {
        public static Chunk from(DocumentChunk c) {
            return new Chunk(c.getDocumentChunkId(), c.getDocumentVersion().getDocumentVersionId(), c.getParagraphRef(),
                    c.getHeading(), c.getChunkText(), c.getPageNumber(), c.getPageEnd(), c.getLineStart(),
                    c.getLineEnd(), c.getStartOffset(), c.getEndOffset(), c.getExtractionVersion());
        }
    }
}
