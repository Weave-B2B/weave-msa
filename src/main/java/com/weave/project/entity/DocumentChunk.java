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

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "document_chunk_id", nullable = false, updatable = false)
    private UUID documentChunkId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_version_id", nullable = false)
    private DocumentVersion documentVersion;

    @Column(name = "chunk_text", nullable = false, columnDefinition = "text")
    private String chunkText;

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

    /** AI 색인으로 만든 청크와 구분하는 출처 값 (A-23 수동 근거) */
    public static final String ORIGIN_MANUAL = "MANUAL";

    /** A-23 수동 근거(청크) 추가. 임베딩은 만들지 않는다 (검색 대상이 아니라 근거 표시·선택용) */
    public static DocumentChunk createManual(DocumentVersion documentVersion, String chunkText, Integer pageNumber,
                                             String paragraphRef, Integer startOffset, Integer endOffset) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.documentVersion = documentVersion;
        chunk.chunkText = chunkText;
        chunk.pageNumber = pageNumber;
        chunk.paragraphRef = paragraphRef;
        chunk.startOffset = startOffset;
        chunk.endOffset = endOffset;
        chunk.chunkOrigin = ORIGIN_MANUAL;
        return chunk;
    }
}
