package com.weave.project.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * baseline_document — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "baseline_document")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BaselineDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "baseline_document_id", nullable = false, updatable = false)
    private UUID baselineDocumentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "baseline_id", nullable = false)
    private Baseline baseline;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_version_id", nullable = false)
    private DocumentVersion documentVersion;

    public static BaselineDocument create(Baseline baseline, DocumentVersion documentVersion) {
        BaselineDocument baselineDocument = new BaselineDocument();
        baselineDocument.baseline = baseline;
        baselineDocument.documentVersion = documentVersion;
        return baselineDocument;
    }
}
