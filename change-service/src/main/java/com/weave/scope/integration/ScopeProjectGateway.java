package com.weave.scope.integration;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** 범위 판단이 필요로 하는 문서·기준선·프로젝트 조회 계약. */
public interface ScopeProjectGateway {
    Map<UUID, ChunkView> getChunks(Collection<UUID> documentChunkIds);

    Optional<UUID> findChunk(UUID documentVersionId, String paragraphRef, Integer pageNumber);

    BaselineSummary getBaselineSummary(UUID baselineId);
    UUID getCurrentBaselineId(UUID projectId);

    Optional<ProjectMembershipContext> findMembershipContext(UUID projectId);

    record ChunkView(UUID documentChunkId, String chunkText, Integer pageNumber, String paragraphRef,
                     Integer startOffset, Integer endOffset, UUID documentVersionId, int documentVersionNo,
                     UUID documentId, String documentTitle, String documentType, Set<UUID> baselineIds) {}

    record BaselineSummary(UUID baselineId, LocalDate baselineEffectiveDate) {}

    record ProjectMembershipContext(UUID projectId, UUID companyId) {}
}
