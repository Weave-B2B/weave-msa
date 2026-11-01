package com.weave.project.entity;

import com.weave.global.util.BusinessTime;
import com.weave.project.entity.enums.DocumentType;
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
@Table(name = "document")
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

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    public static Document create(Project project, String documentTitle, DocumentType documentType, UUID createdBy) {
        Document document = new Document();
        document.project = project;
        document.documentTitle = documentTitle;
        document.documentType = documentType;
        document.createdAt = BusinessTime.now();
        document.createdBy = createdBy;
        return document;
    }
}
