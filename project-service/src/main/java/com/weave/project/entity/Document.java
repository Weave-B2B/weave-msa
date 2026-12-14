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

    private static final java.util.regex.Pattern VERSION_SUFFIX =
            java.util.regex.Pattern.compile("(?i)[-_ ]?v\\d+(\\.\\d+)*\\s*(\\(.*\\))?$");

    /** 버전 표기·확장자·괄호를 뺀 이름 (같은 문서의 다른 버전 파일인지 볼 때) */
    static String stem(String name) {
        return name.replaceAll("(?i)\\.(pdf|xlsx|docx|hwp)$", "").replaceAll("\\s*\\(.*?\\)\\s*", "")
                .replaceAll("(?i)[-_ ]?v\\d+(\\.\\d+)*$", "").trim().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 새 버전 파일 이름을 따라 문서 이름을 바꾼다. 이름이 파일 이름에서 온 것(끝에 -v1.0 같은 버전 표기)이고
     * 버전 표기만 다른 같은 문서일 때만 바꾼다. 사람이 정한 이름은 그대로 둔다.
     */
    public void followVersionFilename(String filename) {
        if (filename == null || documentTitle == null || !VERSION_SUFFIX.matcher(documentTitle.trim()).find()) {
            return;
        }
        String next = filename.replaceAll("(?i)\\.(pdf|xlsx|docx|hwp)$", "").trim();
        if (!next.isEmpty() && stem(next).equals(stem(documentTitle))) {
            this.documentTitle = next;
        }
    }

    /** 문서명·세부 유형 수정 (자동 등록 결과 [수정]). 세부 유형을 바꾸면 그 유형의 문서 유형으로 함께 바뀐다. 문서 코드는 그대로 둔다 */
    public void edit(String title, DocumentSubtype subtype) {
        if (title != null && !title.isBlank()) this.documentTitle = title.trim();
        if (subtype != null) {
            this.documentSubtype = subtype;
            this.documentType = subtype.documentType();
        }
    }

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
