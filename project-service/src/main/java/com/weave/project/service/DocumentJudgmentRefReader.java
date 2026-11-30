package com.weave.project.service;

import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.integration.ProjectDocumentReviewGateway;
import com.weave.project.repository.DocumentChunkRepository;
import com.weave.project.repository.DocumentVersionRepository;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** project 소유 청크의 위치를 보강한 뒤 change 판정 참조를 반환한다. */
@Component
@RequiredArgsConstructor
public class DocumentJudgmentRefReader {
    private final DocumentChunkRepository chunks;
    private final DocumentVersionRepository versions;
    private final ProjectDocumentReviewGateway change;

    public List<ProjectDocumentReviewGateway.DocumentJudgmentRef> read(UUID projectId,
                                                                        Collection<UUID> documentVersionIds) {
        if (documentVersionIds == null || documentVersionIds.isEmpty()) return List.of();
        List<DocumentVersion> documentVersions = versions.findAllById(documentVersionIds);
        List<DocumentChunk> found = chunks.findByDocumentVersionInOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(documentVersions);
        if (found.isEmpty()) return List.of();
        Map<UUID, DocumentChunk> byId = found.stream().collect(Collectors.toMap(
                DocumentChunk::getDocumentChunkId, Function.identity(), (a, b) -> a));
        List<UUID> ids = found.stream().map(DocumentChunk::getDocumentChunkId).toList();
        return change.getAiJudgmentRefs(projectId, ids).stream().map(ref -> {
            DocumentChunk chunk = byId.get(ref.documentChunkId());
            if (chunk == null) return ref;
            return new ProjectDocumentReviewGateway.DocumentJudgmentRef(ref.changeRequestId(), ref.crNumber(),
                    ref.changeRequestTitle(), ref.reviewVersionId(), ref.requestItemId(), ref.itemContent(),
                    ref.aiAnalysisId(), ref.label(), chunk.getDocumentVersion().getDocumentVersionId(),
                    ref.documentChunkId(), chunk.getHeading(), chunk.getPageNumber(), ref.quote());
        }).filter(ref -> ref.documentVersionId() != null)
                .sorted(Comparator.comparing(ProjectDocumentReviewGateway.DocumentJudgmentRef::crNumber,
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(ref -> ref.requestItemId() == null ? null : ref.requestItemId().toString(),
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(ProjectDocumentReviewGateway.DocumentJudgmentRef::pageNumber,
                                Comparator.nullsLast(Integer::compareTo))
                        .thenComparing(ref -> ref.documentChunkId() == null ? null : ref.documentChunkId().toString(),
                                Comparator.nullsLast(String::compareTo)))
                .toList();
    }
}
