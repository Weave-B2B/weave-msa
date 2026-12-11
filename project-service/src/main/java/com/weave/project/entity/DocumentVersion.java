package com.weave.project.entity;

import com.weave.global.util.BusinessTime;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.ProcessingFailedStage;
import com.weave.project.entity.enums.ProcessingStatus;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * document_version — A파트 소유 (ERD v0.6 + 색인 상태 컬럼 추가, ERD 반영 필요)
 *
 * <p>색인(추출·청킹·임베딩) 상태: API에서는 processing*으로 노출한다.
 * 결과는 최신 요청 ID(extraction_request_id)로 온 것만 반영한다.</p>
 */
@Entity
@Table(name = "document_version")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DocumentVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "document_version_id", nullable = false, updatable = false)
    private UUID documentVersionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private Document document;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "file_object_id", nullable = false)
    private FileObject fileObject;

    @Column(name = "document_version_no", nullable = false)
    private Integer documentVersionNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_approval_status", nullable = false, length = 30)
    private DocumentApprovalStatus documentApprovalStatus;

    @Column(name = "document_effective_date")
    private LocalDate documentEffectiveDate;

    /** 색인 상태 (API: processingStatus) */
    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_status", nullable = false, length = 30)
    private ProcessingStatus extractionStatus;

    /** 실패 메시지 (API: errorMessage) */
    @Column(name = "extraction_error", columnDefinition = "text")
    private String extractionError;

    // ---- ERD v0.6 이후 추가 컬럼 (A-20·A-21·DEV-01) ----

    /** 실패 단계 (API: failedStage) */
    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_failed_stage", length = 30)
    private ProcessingFailedStage extractionFailedStage;

    /** 실패 코드 (API: errorCode) 예: PDF_ENCRYPTED, EMPTY_TEXT, EMBEDDING_FAILED */
    @Column(name = "extraction_error_code", length = 100)
    private String extractionErrorCode;

    /** 재시도 가능 여부 (API: retryable) */
    @Column(name = "extraction_retryable")
    private Boolean extractionRetryable;

    /** 추출기 버전 (API: extractionVersion) 예: pdftotext-layout-v1 */
    @Column(name = "extraction_version", length = 100)
    private String extractionVersion;

    /** 추출된 섹션 수 (API: sectionCount) */
    @Column(name = "section_count")
    private Integer sectionCount;

    /** 최신 색인 요청 ID. 이 값과 다른 요청 ID로 온 결과는 무시한다 */
    @Column(name = "extraction_request_id")
    private UUID extractionRequestId;

    @Column(name = "extraction_requested_at")
    private OffsetDateTime extractionRequestedAt;

    @Column(name = "extraction_completed_at")
    private OffsetDateTime extractionCompletedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "version_note", length = 1000)
    private String versionNote;

    public String getVersionNote() { return versionNote; }

    /** 새 버전은 바로 색인 요청 상태(PENDING)로 만든다 */
    public static DocumentVersion create(Document document, FileObject fileObject, int documentVersionNo,
                                         DocumentApprovalStatus approvalStatus, LocalDate effectiveDate,
                                         UUID createdBy) {
        return create(document, fileObject, documentVersionNo, approvalStatus, effectiveDate, null, createdBy);
    }

    public static DocumentVersion create(Document document, FileObject fileObject, int documentVersionNo,
                                         DocumentApprovalStatus approvalStatus, LocalDate effectiveDate,
                                         String versionNote, UUID createdBy) {
        DocumentVersion version = new DocumentVersion();
        version.versionNote = versionNote == null || versionNote.isBlank() ? null : versionNote.trim();
        version.document = document;
        version.fileObject = fileObject;
        version.documentVersionNo = documentVersionNo;
        version.documentApprovalStatus = approvalStatus;
        version.documentEffectiveDate = effectiveDate;
        version.createdAt = BusinessTime.now();
        version.createdBy = createdBy;
        if (document.getDocumentType().isImpactOnly()) {
            version.extractionStatus = ProcessingStatus.STORED;
        } else {
            version.requestProcessing();
        }
        return version;
    }

    /** 색인 없이 저장만 하는 버전 (메일 첨부 자동 저장). 필요하면 나중에 색인을 요청한다 */
    public static DocumentVersion createStored(Document document, FileObject fileObject, String versionNote,
                                               UUID createdBy) {
        DocumentVersion version = new DocumentVersion();
        version.versionNote = versionNote;
        version.document = document;
        version.fileObject = fileObject;
        version.documentVersionNo = 1;
        version.documentApprovalStatus = DocumentApprovalStatus.DRAFT;
        version.createdAt = BusinessTime.now();
        version.createdBy = createdBy;
        version.extractionStatus = ProcessingStatus.STORED;
        return version;
    }

    public boolean isApproved() {
        return documentApprovalStatus == DocumentApprovalStatus.APPROVED;
    }

    public boolean isProcessingReady() {
        return extractionStatus == ProcessingStatus.READY;
    }

    public boolean isRetryable() {
        return extractionStatus == ProcessingStatus.FAILED && Boolean.TRUE.equals(extractionRetryable);
    }

    /** 색인 중단 오류 코드 — 사용자가 대기 중인 색인을 중단했다 */
    public static final String STOPPED_ERROR_CODE = "STOPPED";

    public boolean isProcessingPending() {
        return extractionStatus == ProcessingStatus.PENDING;
    }

    /**
     * 대기 중인 색인을 중단한다 — 요청 ID를 새로 바꿔 이미 보낸 요청의 결과는 무시되게 하고,
     * 다시 색인할 수 있는 실패(STOPPED)로 둔다. 이미 큐에 들어간 작업 자체는 AI 쪽에서 그대로 처리될 수 있다
     */
    public void stopProcessing() {
        this.extractionRequestId = UUID.randomUUID();
        markProcessingFailed(null, STOPPED_ERROR_CODE, "사용자가 색인을 중단했습니다.", true, null);
    }

    /** 다른 문서로 옮긴다 (자동 등록 되돌리기: 분리·옮기기). 버전 번호는 옮긴 문서에서 다시 매긴다 */
    public void moveTo(Document target, int versionNo, String note) {
        this.document = target;
        this.documentVersionNo = versionNo;
        if (note != null) {
            String merged = versionNote == null || versionNote.isBlank() ? note : versionNote + "\n" + note;
            this.versionNote = merged.length() > 1000 ? merged.substring(0, 1000) : merged;
        }
    }

    public void renumber(int versionNo) {
        this.documentVersionNo = versionNo;
    }

    public void changeApprovalStatus(DocumentApprovalStatus approvalStatus) {
        this.documentApprovalStatus = approvalStatus;
    }

    public void changeEffectiveDate(LocalDate effectiveDate) {
        this.documentEffectiveDate = effectiveDate;
    }

    /** 새 요청 ID를 발급하고 PENDING으로 되돌린다 (등록·재시도) */
    public UUID requestProcessing() {
        if (document.getDocumentType().isImpactOnly()) {
            throw new IllegalStateException("영향 산정 엑셀은 임베딩 대상이 아닙니다.");
        }
        this.extractionStatus = ProcessingStatus.PENDING;
        this.extractionRequestId = UUID.randomUUID();
        this.extractionRequestedAt = BusinessTime.now();
        this.extractionCompletedAt = null;
        this.extractionFailedStage = null;
        this.extractionErrorCode = null;
        this.extractionError = null;
        this.extractionRetryable = null;
        this.extractionVersion = null;
        this.sectionCount = null;
        return extractionRequestId;
    }

    public boolean isLatestRequest(UUID requestId) {
        return requestId == null || requestId.equals(extractionRequestId);
    }

    public void markProcessingReady(String extractionVersion, Integer sectionCount) {
        this.extractionStatus = ProcessingStatus.READY;
        this.extractionVersion = extractionVersion;
        this.sectionCount = sectionCount;
        this.extractionFailedStage = null;
        this.extractionErrorCode = null;
        this.extractionError = null;
        this.extractionRetryable = null;
        this.extractionCompletedAt = BusinessTime.now();
    }

    public void markProcessingFailed(ProcessingFailedStage failedStage, String errorCode, String errorMessage,
                                     boolean retryable, String extractionVersion) {
        this.extractionStatus = ProcessingStatus.FAILED;
        this.extractionFailedStage = failedStage;
        this.extractionErrorCode = errorCode;
        this.extractionError = errorMessage;
        this.extractionRetryable = retryable;
        this.extractionVersion = extractionVersion;
        this.sectionCount = null;
        this.extractionCompletedAt = BusinessTime.now();
    }
}
