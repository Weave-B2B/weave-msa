package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.dto.IngestResultRequest;
import com.weave.project.dto.ProcessingRetryResponse;
import com.weave.project.dto.ProcessingStatusResponse;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.Project;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.DocumentVersionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.weave.project.entity.enums.ProcessingStatus;
import java.util.List;
import java.util.UUID;

/**
 * A. 문서 색인 상태 (A-20, A-21) + 색인 결과 반영 (A-MQ-02: 지금은 DEV-01, 나중에 SQS 수신부가 같은 메서드를 쓴다)
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentProcessingService {

    private final DocumentVersionRepository documentVersionRepository;
    private final DocumentService documentService;
    private final DocumentIngestRequester ingestRequester;
    private final ProjectAccessChecker accessChecker;
    private final IngestManifestImporter manifestImporter;

    /** A-20 색인 상태 조회 (프로젝트 멤버) */
    public ProcessingStatusResponse getStatus(UUID projectId, UUID documentId, UUID documentVersionId,
                                              CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        return ProcessingStatusResponse.from(documentService.getVersionInProject(project, documentId, documentVersionId));
    }

    /**
     * DEV-02 처리 중(PENDING)인 문서 버전의 색인 요청을 같은 요청 ID로 다시 보낸다 (local 전용).
     * AI 서버 연결 전에 등록되어 요청이 전달되지 않은 문서를 살리는 용도. 보낸 문서 버전 ID 목록을 돌려준다
     */
    @Transactional
    public List<UUID> resendPendingIngests() {
        List<DocumentVersion> pending = documentVersionRepository.findAllByExtractionStatus(ProcessingStatus.PENDING);
        pending.forEach(ingestRequester::request);
        return pending.stream().map(DocumentVersion::getDocumentVersionId).toList();
    }

    /**
     * DEV-03 실패(FAILED)한 문서 버전을 재시도 가능 여부와 관계없이 새 요청 ID로 다시 색인 요청한다 (local 전용).
     * 서버 환경 문제(도구 미설치 등)로 실패한 문서를 환경을 고친 뒤 살리는 용도
     */
    @Transactional
    public List<UUID> retryFailedIngests() {
        List<DocumentVersion> failed = documentVersionRepository.findAllByExtractionStatus(ProcessingStatus.FAILED);
        failed.forEach(version -> {
            version.requestProcessing();
            ingestRequester.request(version);
        });
        return failed.stream().map(DocumentVersion::getDocumentVersionId).toList();
    }

    /** A-21 색인 재시도 (이 프로젝트의 PM) — FAILED이면서 retryable=true일 때만 */
    @Transactional
    public ProcessingRetryResponse retry(UUID projectId, UUID documentId, UUID documentVersionId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPm(projectId, member);
        DocumentVersion version = documentService.getVersionInProject(project, documentId, documentVersionId);
        if (!version.isRetryable()) {
            throw new BusinessException(ProjectErrorCode.PROCESSING_NOT_RETRYABLE);
        }
        UUID requestId = version.requestProcessing();   // 이후 이전 요청 ID로 온 결과는 무시됨
        ingestRequester.request(version);
        return new ProcessingRetryResponse(version.getDocumentVersionId(), version.getExtractionStatus(), requestId);
    }

    /** 색인 중단 (이 프로젝트의 PM) — 대기(PENDING)일 때만. 중단하면 다시 색인할 수 있는 실패(STOPPED)가 된다 */
    @Transactional
    public ProcessingStatusResponse stop(UUID projectId, UUID documentId, UUID documentVersionId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPm(projectId, member);
        DocumentVersion version = documentService.getVersionInProject(project, documentId, documentVersionId);
        if (!version.isProcessingPending()) {
            throw new BusinessException(ProjectErrorCode.PROCESSING_NOT_STOPPABLE);
        }
        version.stopProcessing();
        return ProcessingStatusResponse.from(version);
    }

    /**
     * 색인 결과 반영 (A-MQ-02). READY에 manifest가 있으면 청크를 document_chunk에 저장한다. requestId가 최신 요청과 다르면 상태를 바꾸지 않고 현재 상태를 돌려준다.
     * requestId를 비우면 최신 요청으로 본다.
     */
    @Transactional
    public ProcessingStatusResponse applyIngestResult(UUID documentVersionId, IngestResultRequest result) {
        DocumentVersion version = documentVersionRepository.findById(documentVersionId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND));
        if (version.getDocument().getDocumentType().isImpactOnly()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "영향 산정 자료에는 색인 결과를 적용할 수 없습니다.");
        }
        if (result.status() == IngestResultRequest.Status.FAILED) {
            requireForFailed("failedStage", result.failedStage());
            requireForFailed("errorCode", result.errorCode() == null || result.errorCode().isBlank() ? null : result.errorCode());
            requireForFailed("retryable", result.retryable());
        }

        if (!version.isLatestRequest(result.requestId())) {
            log.info("[색인 결과] 이전 요청의 결과라 무시. documentVersionId={}, requestId={}, latestRequestId={}",
                    documentVersionId, result.requestId(), version.getExtractionRequestId());
            return ProcessingStatusResponse.from(version);
        }
        switch (result.status()) {
            case READY -> {
                // 청크를 먼저 저장한다. manifest를 못 읽으면 예외로 트랜잭션이 롤백되어 상태도 그대로 남는다 (AI가 재전송)
                if (result.manifest() != null) {
                    manifestImporter.importChunks(version, result.requestId(), result.manifest());
                }
                version.markProcessingReady(result.extractionVersion(), result.sectionCount());
            }
            case FAILED -> version.markProcessingFailed(result.failedStage(), result.errorCode(), result.errorMessage(),
                    result.retryable(), result.extractionVersion());
        }
        return ProcessingStatusResponse.from(version);
    }

    private void requireForFailed(String field, Object value) {
        if (value == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, field + ": status가 FAILED일 때 필수입니다.");
        }
    }
}
