package com.weave.project.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * document_chunk — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "document_chunk")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DocumentChunk {

    /** AI 색인 청크는 AI가 만든 UUID5(문서 버전·조항·추출 버전)를 그대로 쓴다 — 벡터 DB chunk_embedding과 같은 ID */
    @Id
    @Column(name = "document_chunk_id", nullable = false, updatable = false)
    private UUID documentChunkId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_version_id", nullable = false)
    private DocumentVersion documentVersion;

    @Column(name = "chunk_text", nullable = false, columnDefinition = "text")
    private String chunkText;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "masking_report", columnDefinition = "jsonb")
    private com.fasterxml.jackson.databind.JsonNode maskingReport;

    public DocumentChunk recordMasking(com.fasterxml.jackson.databind.JsonNode report) {
        this.maskingReport = report;
        return this;
    }

    @Column(name = "page_number")
    private Integer pageNumber;

    @Column(name = "paragraph_ref", length = 255)
    private String paragraphRef;

    @Column(name = "start_offset")
    private Integer startOffset;

    @Column(name = "end_offset")
    private Integer endOffset;

    @Column(name = "chunk_origin", nullable = false, length = 30)
    private String chunkOrigin;

    // ---- AI 색인 청크의 조항 위치 (수동 청크는 비움) ----
    @Column(name = "heading", length = 500)
    private String heading;

    @Column(name = "page_end")
    private Integer pageEnd;

    @Column(name = "line_start")
    private Integer lineStart;

    @Column(name = "line_end")
    private Integer lineEnd;

    @Column(name = "extraction_version", length = 100)
    private String extractionVersion;

    /** AI 색인으로 만든 청크와 구분하는 출처 값 (A-23 수동 근거) */
    public static final String ORIGIN_MANUAL = "MANUAL";

    /** AI 색인 manifest로 저장한 청크 */
    public static final String ORIGIN_AI_INDEX = "AI_INDEX";

    /** A-23 수동 근거(청크) 추가. 임베딩은 만들지 않는다 (검색 대상이 아니라 근거 표시·선택용) */
    public static DocumentChunk createManual(DocumentVersion documentVersion, String chunkText, Integer pageNumber,
                                             String paragraphRef, Integer startOffset, Integer endOffset) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.documentChunkId = UUID.randomUUID();
        chunk.documentVersion = documentVersion;
        chunk.chunkText = chunkText;
        chunk.pageNumber = pageNumber;
        chunk.paragraphRef = paragraphRef;
        chunk.startOffset = startOffset;
        chunk.endOffset = endOffset;
        chunk.chunkOrigin = ORIGIN_MANUAL;
        return chunk;
    }

    /** AI 색인 청크. ID·원문·위치는 manifest 그대로 저장하고 바꾸지 않는다 (청크는 불변) */
    public static DocumentChunk createIndexed(UUID documentChunkId, DocumentVersion documentVersion, String sectionId,
                                              String heading, String chunkText, Integer pageStart, Integer pageEnd,
                                              Integer lineStart, Integer lineEnd, Integer startOffset, Integer endOffset,
                                              String extractionVersion) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.documentChunkId = documentChunkId;
        chunk.documentVersion = documentVersion;
        chunk.paragraphRef = sectionId;
        chunk.heading = heading;
        chunk.chunkText = chunkText;
        chunk.pageNumber = pageStart;
        chunk.pageEnd = pageEnd;
        chunk.lineStart = lineStart;
        chunk.lineEnd = lineEnd;
        chunk.startOffset = startOffset;
        chunk.endOffset = endOffset;
        chunk.extractionVersion = extractionVersion;
        chunk.chunkOrigin = ORIGIN_AI_INDEX;
        return chunk;
    }
}
