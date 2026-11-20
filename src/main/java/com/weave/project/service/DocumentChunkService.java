package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.response.PageRequests;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.ChunkResponse;
import com.weave.project.dto.ManualChunkCreateRequest;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.Project;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.DocumentChunkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** A. 문서 청크 — 원문 조회(A-22)·수동 근거 추가(A-23) */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentChunkService {

    private static final Sort CHUNK_ORDER = Sort.by(Sort.Order.asc("pageNumber"), Sort.Order.asc("startOffset"),
            Sort.Order.asc("documentChunkId"));

    private final DocumentChunkRepository documentChunkRepository;
    private final DocumentService documentService;
    private final ProjectAccessChecker accessChecker;

    /** A-22 청크 조회 (프로젝트 멤버) — 페이지 → 시작 위치 순. pageNumber를 주면 그 페이지만 */
    public PageResponse<ChunkResponse> list(UUID projectId, UUID documentId, UUID documentVersionId,
                                            CurrentMember member, Integer pageNumber, int page, int size) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        DocumentVersion version = documentService.getVersionInProject(project, documentId, documentVersionId);
        PageRequest pageable = PageRequests.of(page, size, CHUNK_ORDER);
        Page<DocumentChunk> chunks = pageNumber == null
                ? documentChunkRepository.findByDocumentVersion(version, pageable)
                : documentChunkRepository.findByDocumentVersionAndPageNumber(version, pageNumber, pageable);
        return PageResponse.of(chunks, chunks.getContent().stream().map(ChunkResponse::from).toList());
    }

    /** A-23 수동 근거(청크) 추가 (이 프로젝트의 PM) */
    @Transactional
    public ChunkResponse addManual(UUID projectId, UUID documentId, UUID documentVersionId, CurrentMember member,
                                   ManualChunkCreateRequest request) {
        Project project = accessChecker.getProjectAsPm(projectId, member);
        DocumentVersion version = documentService.getVersionInProject(project, documentId, documentVersionId);
        if (version.getDocument().getDocumentType().isImpactOnly()) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT, "영향 산정 자료를 계약 근거 청크로 등록할 수 없습니다.");
        }
        if (request.startOffset() != null && request.endOffset() != null
                && request.endOffset() < request.startOffset()) {
            throw new BusinessException(ProjectErrorCode.CHUNK_POSITION_INVALID);
        }
        DocumentChunk chunk = documentChunkRepository.save(DocumentChunk.createManual(version,
                request.chunkText().trim(), request.pageNumber(),
                request.paragraphRef() == null || request.paragraphRef().isBlank() ? null : request.paragraphRef().trim(),
                request.startOffset(), request.endOffset()));
        return ChunkResponse.from(chunk);
    }
}
