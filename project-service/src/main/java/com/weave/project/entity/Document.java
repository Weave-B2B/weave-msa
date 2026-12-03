package com.weave.project.entity;

import com.weave.global.util.BusinessTime;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.DocumentSubtype;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * document — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "document", uniqueConstraints = @UniqueConstraint(name = "uk_document_project_code",
        columnNames = {"project_id", "document_code"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "document_id", nullable = false, updatable = false)
    private UUID documentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "document_title", nullable = false, length = 500)
    private String documentTitle;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, length = 30)
    private DocumentType documentType;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_subtype", nullable = false, length = 40)
    private DocumentSubtype documentSubtype;

    /** 문서 코드 — 등록할 때 프로젝트 안에서 유형별로 발급 (예: CTR-001). 화면에는 버전과 함께 CTR-001-v1로 보인다 */
    @Column(name = "document_code", length = 30)
    private String documentCode;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    /** 문서 삭제 (소프트 삭제) — 목록·이름 확인에서 빠진다. 과거 기준선 이력은 남는다 */
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "deleted_by")
    private UUID deletedBy;

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void delete(UUID memberId) {
        this.deletedAt = BusinessTime.now();
        this.deletedBy = memberId;
    }

    /** 휴지통에서 복원 */
    public void restore() {
        this.deletedAt = null;
        this.deletedBy = null;
    }

    public static Document create(Project project, String documentTitle, DocumentType documentType,
                                  String documentCode, UUID createdBy) {
        return create(project, documentTitle, documentType, null, documentCode, createdBy);
    }

    /** subtype을 비우면 유형의 대표 세부 유형. 유형과 짝이 맞지 않으면 IllegalArgumentException */
    public static Document create(Project project, String documentTitle, DocumentType documentType,
                                  DocumentSubtype subtype, String documentCode, UUID createdBy) {
        if (subtype != null && subtype.documentType() != documentType) {
            throw new IllegalArgumentException("세부 유형과 문서 유형이 맞지 않습니다: " + subtype + " / " + documentType);
        }
        Document document = new Document();
        document.documentSubtype = subtype != null ? subtype : DocumentSubtype.defaultFor(documentType);
        document.project = project;
        document.documentTitle = documentTitle;
        document.documentType = documentType;
        document.documentCode = documentCode;
        document.createdAt = BusinessTime.now();
        document.createdBy = createdBy;
        return document;
    }
}
