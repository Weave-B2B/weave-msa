package com.weave.project.dto;

import com.weave.project.entity.DocumentChunk;

import java.util.UUID;

/** A-22 문서 청크(원문) — 페이지·텍스트 위치 포함. chunkOrigin이 MANUAL이면 사람이 추가한 근거 (A-23) */
public record ChunkResponse(
        UUID documentChunkId,
        String chunkText,
        Integer pageNumber,
        String paragraphRef,
        Integer startOffset,
        Integer endOffset,
        String chunkOrigin, String heading, com.fasterxml.jackson.databind.JsonNode masking
) {
    public static ChunkResponse from(DocumentChunk c) {
        return new ChunkResponse(c.getDocumentChunkId(), c.getChunkText(), c.getPageNumber(), c.getParagraphRef(),
                c.getStartOffset(), c.getEndOffset(), c.getChunkOrigin(), c.getHeading(), c.getMaskingReport());
    }
}
