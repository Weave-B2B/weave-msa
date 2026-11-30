package com.weave.project.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.integration.ProjectDocumentReviewGateway;
import com.weave.project.repository.DocumentChunkRepository;
import com.weave.project.repository.DocumentVersionRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DocumentJudgmentRefReaderTest {
    private final DocumentChunkRepository chunks = mock(DocumentChunkRepository.class);
    private final DocumentVersionRepository versions = mock(DocumentVersionRepository.class);
    private final ProjectDocumentReviewGateway change = mock(ProjectDocumentReviewGateway.class);
    private final DocumentJudgmentRefReader reader = new DocumentJudgmentRefReader(chunks, versions, change);

    @Test
    @DisplayName("모든 출처의 청크 ID로 change 판정을 보강하고 정렬한다")
    void enrichesAndSortsByPostgresUuidTextOrder() {
        UUID versionId = UUID.randomUUID();
        DocumentVersion version = mock(DocumentVersion.class);
        when(version.getDocumentVersionId()).thenReturn(versionId);
        when(versions.findAllById(List.of(versionId))).thenReturn(List.of(version));
        UUID firstId = UUID.fromString("80000000-0000-0000-0000-000000000001");
        UUID secondId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        DocumentChunk first = chunk(firstId, version, 2, "B");
        DocumentChunk second = chunk(secondId, version, 1, "A");
        when(chunks.findByDocumentVersionInOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(List.of(version)))
                .thenReturn(List.of(first, second));
        when(change.getAiJudgmentRefs(any(), any())).thenReturn(List.of(
                ref(UUID.fromString("80000000-0000-0000-0000-000000000002"), firstId, "CR-01"),
                ref(UUID.fromString("10000000-0000-0000-0000-000000000002"), secondId, "CR-01")));

        var result = reader.read(UUID.randomUUID(), List.of(versionId));

        assertEquals(List.of(second.getDocumentChunkId(), first.getDocumentChunkId()),
                result.stream().map(ProjectDocumentReviewGateway.DocumentJudgmentRef::documentChunkId).toList());
        assertEquals(versionId, result.getFirst().documentVersionId());
        assertEquals("A", result.getFirst().heading());
        verify(change).getAiJudgmentRefs(any(), eq(List.of(firstId, secondId)));
    }

    @Test
    @DisplayName("청크가 없으면 change를 호출하지 않는다")
    void skipsChangeWhenNoChunksExist() {
        DocumentVersion version = mock(DocumentVersion.class);
        UUID versionId = UUID.randomUUID();
        when(versions.findAllById(List.of(versionId))).thenReturn(List.of(version));
        when(chunks.findByDocumentVersionInOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(List.of(version)))
                .thenReturn(List.of());

        assertEquals(List.of(), reader.read(UUID.randomUUID(), List.of(versionId)));
        verifyNoInteractions(change);
    }

    private static DocumentChunk chunk(UUID id, DocumentVersion version, int page, String heading) {
        DocumentChunk chunk = mock(DocumentChunk.class);
        when(chunk.getDocumentChunkId()).thenReturn(id);
        when(chunk.getDocumentVersion()).thenReturn(version);
        when(chunk.getPageNumber()).thenReturn(page);
        when(chunk.getHeading()).thenReturn(heading);
        return chunk;
    }

    private static ProjectDocumentReviewGateway.DocumentJudgmentRef ref(UUID item, UUID chunk, String cr) {
        return new ProjectDocumentReviewGateway.DocumentJudgmentRef(UUID.randomUUID(), cr, "title", UUID.randomUUID(),
                item, "item", UUID.randomUUID(), "CHANGE", null, chunk, null, null, "quote");
    }
}
