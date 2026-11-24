package com.weave.scope.dto;

import com.weave.scope.integration.ScopeProjectGateway.ChunkView;
import com.weave.scope.entity.enums.ConflictType;
import com.weave.scope.entity.enums.EvidenceOrigin;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * C-05 근거 인용 상세 조회 응답
 */
public record EvidenceDetailResponse(
        UUID itemEvidenceId,
        UUID requestItemId,
        String quote,
        EvidenceOrigin evidenceOrigin,
        UUID aiAnalysisId,
        ConflictType conflictType,
        Boolean locationVerified,
        UUID createdBy,
        OffsetDateTime createdAt,
        boolean excluded,
        OffsetDateTime excludedAt,
        UUID excludedBy,
        String exclusionReason,
        // 인용 위치 (A 문서 청크). A 연동 전이거나 청크를 찾지 못하면 null
        Source source
) {

    public record Source(
            UUID documentChunkId,
            UUID documentId,
            String documentTitle,
            String documentType,
            UUID documentVersionId,
            Integer documentVersionNo,
            Integer pageNumber,
            String paragraphRef,
            Integer startOffset,
            Integer endOffset
    ) {

        /** A 청크 → 인용 위치. 청크를 찾지 못했으면 null */
        public static Source from(ChunkView chunk) {
            if (chunk == null) {
                return null;
            }
            return new Source(
                    chunk.documentChunkId(),
                    chunk.documentId(),
                    chunk.documentTitle(),
                    chunk.documentType(),
                    chunk.documentVersionId(),
                    chunk.documentVersionNo(),
                    chunk.pageNumber(),
                    chunk.paragraphRef(),
                    chunk.startOffset(),
                    chunk.endOffset()
            );
        }
    }
}
