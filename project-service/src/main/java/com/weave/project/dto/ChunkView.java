package com.weave.project.dto;

import java.util.Set;
import java.util.UUID;

/** ProjectFacade.getChunks: 청크 본문·위치와 소속 문서 정보 (C 근거 표시·검증) */
public record ChunkView(
        UUID documentChunkId,
        String chunkText,
        Integer pageNumber,
        String paragraphRef,
        Integer startOffset,
        Integer endOffset,
        UUID documentVersionId,
        int documentVersionNo,
        UUID documentId,
        String documentTitle,
        String documentType,
        /** 이 문서 버전이 들어간 기준선 ID (baseline_document). 없으면 빈 Set */
        Set<UUID> baselineIds
) {
}
