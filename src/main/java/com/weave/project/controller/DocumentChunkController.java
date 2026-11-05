package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.ChunkResponse;
import com.weave.project.dto.ManualChunkCreateRequest;
import com.weave.project.service.DocumentChunkService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** A. 문서 청크 (A-22 원문 조회, A-23 수동 근거 추가) */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/documents/{documentId}/versions/{documentVersionId}/chunks")
@RequiredArgsConstructor
public class DocumentChunkController {

    private final DocumentChunkService documentChunkService;

    /** A-22 문서 청크(원문) 조회 — 페이지·텍스트 위치 포함 */
    @GetMapping
    public PageResponse<ChunkResponse> list(@PathVariable UUID projectId, @PathVariable UUID documentId,
                                            @PathVariable UUID documentVersionId, CurrentMember member,
                                            @RequestParam(required = false) Integer pageNumber,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        return documentChunkService.list(projectId, documentId, documentVersionId, member, pageNumber, page, size);
    }

    /** A-23 수동 근거(청크) 추가 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChunkResponse addManual(@PathVariable UUID projectId, @PathVariable UUID documentId,
                                   @PathVariable UUID documentVersionId, CurrentMember member,
                                   @Valid @RequestBody ManualChunkCreateRequest request) {
        return documentChunkService.addManual(projectId, documentId, documentVersionId, member, request);
    }
}
