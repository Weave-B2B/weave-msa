package com.weave.project.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * document_version — A파트 소유 (ERD v0.6)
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

    @Column(name = "document_approval_status", nullable = false, length = 30)
    private String documentApprovalStatus;

    @Column(name = "document_effective_date")
    private LocalDate documentEffectiveDate;

    @Column(name = "extraction_status", nullable = false, length = 30)
    private String extractionStatus;

    @Column(name = "extraction_error", columnDefinition = "text")
    private String extractionError;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
}
