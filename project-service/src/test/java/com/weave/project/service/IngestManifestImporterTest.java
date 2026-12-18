package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.storage.ObjectStorage;
import com.weave.project.dto.IngestResultRequest.ManifestRef;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.DocumentChunkRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class IngestManifestImporterTest {

    private final ObjectStorage storage = mock(ObjectStorage.class);
    private final DocumentChunkRepository repository = mock(DocumentChunkRepository.class);
    private final IngestManifestImporter importer =
            new IngestManifestImporter(storage, repository, new ObjectMapper().findAndRegisterModules());

    private final UUID versionId = UUID.randomUUID();
    private final UUID requestId = UUID.randomUUID();
    private final UUID chunkA = UUID.randomUUID();
    private final UUID chunkB = UUID.randomUUID();
    private DocumentVersion version;

    @BeforeEach
    void setUp() {
        version = mock(DocumentVersion.class);
        when(version.getDocumentVersionId()).thenReturn(versionId);
    }

    private String manifest(UUID dv, UUID req) {
        return """
                {"schemaVersion":"1.0","requestId":"%s","documentVersionId":"%s","extractionVersion":"pdftotext-layout-v1",
                 "embeddingProfileId":"p","chunkCount":2,"chunks":[
                  {"chunkId":"%s","sectionId":"SOW-01","heading":"01. 범위","text":"회원가입 포함","pageStart":1,"pageEnd":1,
                   "lineStart":3,"lineEnd":4,"startOffset":10,"endOffset":30,"featureId":null,"textSha256":"x"},
                  {"chunkId":"%s","sectionId":"SOW-02","heading":"02. 제외","text":"배송 연동 제외","pageStart":2,"pageEnd":2,
                   "lineStart":1,"lineEnd":2,"startOffset":40,"endOffset":60,"masking":{"status":"OFF"}}]}
                """.formatted(req, dv, chunkA, chunkB);
    }

    private ManifestRef stored(String json) throws Exception {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        when(storage.readObject("weave-dev-files", "indexing/r/manifest.json")).thenReturn(Optional.of(body));
        return new ManifestRef("weave-dev-files", "indexing/r/manifest.json", sha);
    }

    @SuppressWarnings("unchecked")
    @Test
    @DisplayName("manifest 청크를 AI 청크 ID 그대로 저장하고, 이미 있는 청크는 다시 저장하지 않는다")
    void importsNewChunksWithAiIds() throws Exception {
        ManifestRef ref = stored(manifest(versionId, requestId));
        DocumentChunk existing = DocumentChunk.createIndexed(chunkA, version, "SOW-01", "01. 범위", "회원가입 포함",
                1, 1, 3, 4, 10, 30, "pdftotext-layout-v1");
        when(repository.findAllById(any())).thenReturn(List.of(existing));

        assertThat(importer.importChunks(version, requestId, ref)).isEqualTo(1);

        ArgumentCaptor<List<DocumentChunk>> saved = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(saved.capture());
        DocumentChunk c = saved.getValue().get(0);
        assertThat(c.getDocumentChunkId()).isEqualTo(chunkB);
        assertThat(c.getParagraphRef()).isEqualTo("SOW-02");
        assertThat(com.weave.project.dto.ChunkResponse.from(c).masking().path("status").asText()).isEqualTo("OFF");
        assertThat(c.getHeading()).isEqualTo("02. 제외");
        assertThat(c.getPageNumber()).isEqualTo(2);
        assertThat(c.getLineEnd()).isEqualTo(2);
        assertThat(c.getExtractionVersion()).isEqualTo("pdftotext-layout-v1");
        assertThat(c.getChunkOrigin()).isEqualTo(DocumentChunk.ORIGIN_AI_INDEX);
    }

    @Test
    @DisplayName("SHA-256이 다르면 저장하지 않고 INVALID")
    void checksumMismatch() throws Exception {
        ManifestRef ref = stored(manifest(versionId, requestId));
        ManifestRef wrong = new ManifestRef(ref.bucket(), ref.key(), "0".repeat(64));
        assertCode(() -> importer.importChunks(version, requestId, wrong), ProjectErrorCode.INGEST_MANIFEST_INVALID);
        verify(repository, never()).saveAll(any());
    }

    @Test
    @DisplayName("다른 문서 버전·다른 요청의 manifest는 INVALID")
    void mismatchedOwner() throws Exception {
        ManifestRef otherDoc = stored(manifest(UUID.randomUUID(), requestId));
        assertCode(() -> importer.importChunks(version, requestId, otherDoc), ProjectErrorCode.INGEST_MANIFEST_INVALID);
        ManifestRef otherReq = stored(manifest(versionId, UUID.randomUUID()));
        assertCode(() -> importer.importChunks(version, requestId, otherReq), ProjectErrorCode.INGEST_MANIFEST_INVALID);
        verify(repository, never()).saveAll(any());
    }

    @Test
    @DisplayName("S3 일시 장애는 UNAVAILABLE(재시도 가능), 파일 없음은 INVALID")
    void storageErrors() {
        ManifestRef ref = new ManifestRef("weave-dev-files", "k", "0".repeat(64));
        when(storage.readObject("weave-dev-files", "k")).thenThrow(new RuntimeException("timeout"));
        assertCode(() -> importer.importChunks(version, requestId, ref), ProjectErrorCode.INGEST_MANIFEST_UNAVAILABLE);

        ManifestRef missing = new ManifestRef("weave-dev-files", "missing", "0".repeat(64));
        when(storage.readObject("weave-dev-files", "missing")).thenReturn(Optional.empty());
        assertCode(() -> importer.importChunks(version, requestId, missing), ProjectErrorCode.INGEST_MANIFEST_INVALID);
    }

    private static void assertCode(Runnable call, ProjectErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(code);
    }
}
