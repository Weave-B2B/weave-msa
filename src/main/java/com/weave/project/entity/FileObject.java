package com.weave.project.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * file_object — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "file_object")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FileObject {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "file_object_id", nullable = false, updatable = false)
    private UUID fileObjectId;

    // FK -> company (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "object_key", nullable = false, columnDefinition = "text")
    private String objectKey;

    @Column(name = "original_filename", nullable = false, length = 500)
    private String originalFilename;

    @Column(name = "mime_type", nullable = false, length = 100)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "sha256", nullable = false, length = 64, columnDefinition = "char(64)")
    private String sha256;

    @Column(name = "upload_status", nullable = false, length = 30)
    private String uploadStatus;

    @Column(name = "file_purpose", nullable = false, length = 30)
    private String filePurpose;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
}
