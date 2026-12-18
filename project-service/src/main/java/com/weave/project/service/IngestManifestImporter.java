package com.weave.project.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.storage.ObjectStorage;
import com.weave.project.dto.IngestResultRequest;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.DocumentChunkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * AI 색인 결과 manifest(S3)를 읽어 청크를 document_chunk에 저장한다.
 * 청크 ID는 AI가 만든 UUID 그대로 써서 벡터 DB(chunk_embedding)·Agent2 근거와 같은 ID를 공유한다.
 * 같은 결과를 다시 받아도 이미 있는 청크는 건드리지 않는다 (청크는 불변).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IngestManifestImporter {

    private final ObjectStorage objectStorage;
    private final DocumentChunkRepository documentChunkRepository;
    private final ObjectMapper objectMapper;

    /** 저장한 새 청크 수 */
    public int importChunks(DocumentVersion version, UUID requestId, IngestResultRequest.ManifestRef ref) {
        byte[] body = read(ref);
        if (!sha256(body).equals(ref.sha256())) {
            throw invalid("SHA-256이 결과 메시지와 다름");
        }
        Manifest manifest;
        try {
            manifest = objectMapper.readValue(body, Manifest.class);
        } catch (IOException e) {
            throw invalid("JSON을 읽을 수 없음");
        }
        if (!version.getDocumentVersionId().equals(manifest.documentVersionId())) {
            throw invalid("다른 문서 버전의 manifest");
        }
        if (requestId != null && !requestId.equals(manifest.requestId())) {
            throw invalid("다른 색인 요청의 manifest");
        }
        List<Manifest.Chunk> chunks = manifest.chunks() == null ? List.of() : manifest.chunks();
        for (Manifest.Chunk c : chunks) {
            if (c.chunkId() == null || c.text() == null || c.text().isBlank()) {
                throw invalid("청크 ID·원문 누락");
            }
        }
        var incoming = chunks.stream().collect(java.util.stream.Collectors.toMap(Manifest.Chunk::chunkId, x -> x));
        Set<UUID> existing = new HashSet<>();
        documentChunkRepository.findAllById(chunks.stream().map(Manifest.Chunk::chunkId).toList())
                .forEach(c -> {
                    var row = incoming.get(c.getDocumentChunkId());
                    if (!version.getDocumentVersionId().equals(c.getDocumentVersion().getDocumentVersionId())
                            || !java.util.Objects.equals(row.text(), c.getChunkText())
                            || !java.util.Objects.equals(row.heading(), c.getHeading())) {
                        throw invalid("청크 버전 또는 내용 불일치");
                    }
                    c.recordMasking(row.masking());
                    existing.add(c.getDocumentChunkId());
                });
        List<DocumentChunk> fresh = chunks.stream()
                .filter(c -> !existing.contains(c.chunkId()))
                .map(c -> DocumentChunk.createIndexed(c.chunkId(), version, c.sectionId(), c.heading(), c.text(),
                        c.pageStart(), c.pageEnd(), c.lineStart(), c.lineEnd(), c.startOffset(), c.endOffset(),
                        manifest.extractionVersion()).recordMasking(c.masking()))
                .toList();
        documentChunkRepository.saveAll(fresh);
        log.info("[색인 결과] 청크 저장. documentVersionId={}, 새 청크={}, 기존={}",
                version.getDocumentVersionId(), fresh.size(), existing.size());
        return fresh.size();
    }

    private byte[] read(IngestResultRequest.ManifestRef ref) {
        try {
            return objectStorage.readObject(ref.bucket(), ref.key())
                    .orElseThrow(() -> invalid("파일 없음: " + ref.key()));
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {   // S3 일시 장애 — AI가 같은 결과를 다시 보내면 된다
            log.warn("[색인 결과] manifest 읽기 실패. key={}, error={}", ref.key(), e.getClass().getSimpleName());
            throw new BusinessException(ProjectErrorCode.INGEST_MANIFEST_UNAVAILABLE);
        }
    }

    private static BusinessException invalid(String detail) {
        return new BusinessException(ProjectErrorCode.INGEST_MANIFEST_INVALID,
                ProjectErrorCode.INGEST_MANIFEST_INVALID.getMessage() + " (" + detail + ")");
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** AI manifest (schemaVersion 1.0) 중 저장에 쓰는 필드 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Manifest(UUID requestId, UUID documentVersionId, String extractionVersion, List<Chunk> chunks) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        record Chunk(UUID chunkId, String sectionId, String heading, String text, Integer pageStart, Integer pageEnd,
                     Integer lineStart, Integer lineEnd, Integer startOffset, Integer endOffset, com.fasterxml.jackson.databind.JsonNode masking) {
        }
    }
}
