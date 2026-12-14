package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.DocumentCreateRequest;
import com.weave.project.dto.DocumentCreateResponse;
import com.weave.project.dto.DocumentNameCheckResponse;
import com.weave.project.dto.DocumentSummaryResponse;
import com.weave.project.dto.DocumentVersionCreateRequest;
import com.weave.project.dto.DocumentVersionResponse;
import com.weave.project.dto.DocumentVersionUpdateRequest;
import com.weave.project.dto.ProcessingRetryResponse;
import com.weave.project.dto.ProcessingStatusResponse;
import com.weave.project.entity.enums.DocumentCategory;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.service.DocumentProcessingService;
import com.weave.project.service.DocumentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/**
 * A. 문서·버전 (A-11 ~ A-14, A-34) + 색인 상태 (A-20, A-21). 청크(A-22, A-23)는 DocumentChunkController
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;
    private final DocumentProcessingService processingService;
    private final com.weave.project.service.DocumentRegistrationJudgmentService registrationJudgmentService;

    /** A-12 문서 등록 (첫 버전) */
    @PostMapping
    public ResponseEntity<DocumentCreateResponse> create(@PathVariable UUID projectId, CurrentMember member,
                                                         @Valid @RequestBody DocumentCreateRequest request) {
        DocumentCreateResponse response = documentService.create(projectId, member, request);
        URI location = URI.create("/api/v1/projects/" + projectId + "/documents/" + response.documentId());
        return ResponseEntity.created(location).body(response);
    }

    /** 문서 자동 등록 판단 — 올린 파일의 종류·새 문서/새 버전·문서명을 AI가 정한다. 저장하지 않는다 */
    @PostMapping("/registration-judgments")
    public com.weave.project.dto.DocumentRegistrationJudgmentDtos.JudgmentResponse judgeRegistration(
            @PathVariable UUID projectId, CurrentMember member,
            @Valid @RequestBody com.weave.project.dto.DocumentRegistrationJudgmentDtos.JudgeRequest request) {
        return registrationJudgmentService.judge(projectId, member, request.fileObjectId());
    }

    /** A-11 문서 목록 (유형 또는 분류 탭, 제목·문서 코드 검색) */
    @GetMapping
    public PageResponse<DocumentSummaryResponse> list(@PathVariable UUID projectId, CurrentMember member,
                                                      @RequestParam(required = false) DocumentType documentType,
                                                      @RequestParam(required = false) DocumentCategory category,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return documentService.list(projectId, member, documentType, category, keyword, page, size);
    }

    /** 같은 이름 문서 확인 — "동일한 이름이 있어요" */
    @GetMapping("/name-check")
    public DocumentNameCheckResponse checkName(@PathVariable UUID projectId, CurrentMember member,
                                               @RequestParam String documentTitle) {
        return documentService.checkName(projectId, member, documentTitle);
    }

    /** 같은 내용의 파일이 이미 있는지 — 파일을 고른 순간 화면이 미리 확인 (sha256 소문자 16진수) */
    @GetMapping("/duplicate-check")
    public com.weave.project.dto.DuplicateFileResponse duplicateCheck(
            @PathVariable UUID projectId, CurrentMember member,
            @RequestParam String sha256,
            @RequestParam(required = false) DocumentType documentType,
            @RequestParam(required = false) com.weave.project.entity.enums.DocumentApprovalStatus documentApprovalStatus,
            @RequestParam(required = false) java.time.LocalDate documentEffectiveDate) {
        return documentService.checkDuplicate(projectId, member, sha256,
                documentType, documentApprovalStatus, documentEffectiveDate);
    }

    /** 휴지통 — 삭제한 문서 */
    @GetMapping("/trash")
    public java.util.List<com.weave.project.dto.DocumentTrashResponse> trash(@PathVariable UUID projectId, CurrentMember member) {
        return documentService.listTrash(projectId, member);
    }

    /** 휴지통에서 복원 */
    @PostMapping("/{documentId}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restore(@PathVariable UUID projectId, @PathVariable UUID documentId, CurrentMember member) {
        documentService.restore(projectId, documentId, member);
    }

    /** 완전 삭제 — 휴지통에 있는 문서만. 과거 기준선에 쓰인 문서는 거절 */
    @DeleteMapping("/{documentId}/permanent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void purge(@PathVariable UUID projectId, @PathVariable UUID documentId, CurrentMember member) {
        documentService.purge(projectId, documentId, member);
    }

    /** 문서 삭제 (휴지통으로 이동). 현재 기준선에 포함된 문서는 거절 */
    @DeleteMapping("/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID projectId, @PathVariable UUID documentId, CurrentMember member) {
        documentService.delete(projectId, documentId, member);
    }

    /** A-13 새 버전 등록 */
    @PostMapping("/{documentId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentCreateResponse addVersion(@PathVariable UUID projectId, @PathVariable UUID documentId,
                                             CurrentMember member,
                                             @Valid @RequestBody DocumentVersionCreateRequest request) {
        return documentService.addVersion(projectId, documentId, member, request);
    }

    /** A-14 버전 이력 */
    @GetMapping("/{documentId}/versions")
    public PageResponse<DocumentVersionResponse> listVersions(@PathVariable UUID projectId,
                                                              @PathVariable UUID documentId, CurrentMember member,
                                                              @RequestParam(defaultValue = "0") int page,
                                                              @RequestParam(defaultValue = "20") int size) {
        return documentService.listVersions(projectId, documentId, member, page, size);
    }

    /** 문서명·세부 유형 수정 (자동 등록 결과 [수정]) */
    @PatchMapping("/{documentId}")
    public com.weave.project.dto.DocumentSummaryResponse edit(@PathVariable UUID projectId, @PathVariable UUID documentId,
            CurrentMember member, @Valid @RequestBody com.weave.project.dto.DocumentVersionMoveDtos.EditRequest request) {
        return documentService.edit(projectId, documentId, member, request);
    }

    /** 되돌리기: 잘못 붙은 버전을 새 문서로 분리 */
    @PostMapping("/{documentId}/versions/{documentVersionId}/split")
    public com.weave.project.dto.DocumentVersionMoveDtos.MoveResponse splitVersion(
            @PathVariable UUID projectId, @PathVariable UUID documentId, @PathVariable UUID documentVersionId,
            CurrentMember member, @Valid @RequestBody com.weave.project.dto.DocumentVersionMoveDtos.SplitRequest request) {
        return documentService.splitVersion(projectId, documentId, documentVersionId, member, request);
    }

    /** 되돌리기: 버전을 다른 문서의 새 버전으로 옮기기 */
    @PostMapping("/{documentId}/versions/{documentVersionId}/move")
    public com.weave.project.dto.DocumentVersionMoveDtos.MoveResponse moveVersion(
            @PathVariable UUID projectId, @PathVariable UUID documentId, @PathVariable UUID documentVersionId,
            CurrentMember member, @Valid @RequestBody com.weave.project.dto.DocumentVersionMoveDtos.MoveRequest request) {
        return documentService.moveVersion(projectId, documentId, documentVersionId, member, request);
    }

    /** 문서 버전을 봤다고 남긴다 — 보관함 NEW·새 버전 배지를 내 화면에서 지운다 */
    @PostMapping("/{documentId}/versions/{documentVersionId}/seen")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markSeen(@PathVariable UUID projectId, @PathVariable UUID documentId,
                         @PathVariable UUID documentVersionId, CurrentMember member) {
        documentService.markSeen(projectId, documentId, documentVersionId, member);
    }

    /** A-34 버전 승인 상태 변경 */
    @PatchMapping("/{documentId}/versions/{documentVersionId}")
    public DocumentVersionResponse updateVersion(@PathVariable UUID projectId, @PathVariable UUID documentId,
                                                 @PathVariable UUID documentVersionId, CurrentMember member,
                                                 @Valid @RequestBody DocumentVersionUpdateRequest request) {
        return documentService.updateVersion(projectId, documentId, documentVersionId, member, request);
    }

    /** A-20 색인 상태 조회 */
    @GetMapping("/{documentId}/versions/{documentVersionId}/processing")
    public ProcessingStatusResponse getProcessing(@PathVariable UUID projectId, @PathVariable UUID documentId,
                                                  @PathVariable UUID documentVersionId, CurrentMember member) {
        return processingService.getStatus(projectId, documentId, documentVersionId, member);
    }

    /** 색인 중단 — 추출 대기 중일 때만. 다시 색인할 수 있는 실패(STOPPED)가 된다 */
    @PostMapping("/{documentId}/versions/{documentVersionId}/processing/stop")
    public ProcessingStatusResponse stopProcessing(@PathVariable UUID projectId, @PathVariable UUID documentId,
                                                   @PathVariable UUID documentVersionId, CurrentMember member) {
        return processingService.stop(projectId, documentId, documentVersionId, member);
    }

    /** A-21 색인 재시도 */
    @PostMapping("/{documentId}/versions/{documentVersionId}/processing/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ProcessingRetryResponse retryProcessing(@PathVariable UUID projectId, @PathVariable UUID documentId,
                                                   @PathVariable UUID documentVersionId, CurrentMember member) {
        return processingService.retry(projectId, documentId, documentVersionId, member);
    }
}
