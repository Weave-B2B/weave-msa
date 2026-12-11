package com.weave.project.entity;

import com.weave.project.entity.enums.JudgmentRole;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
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

    /** 판단 역할 (화면 기준 추가, ERD 반영 필요). 기준선은 만든 뒤 바꾸지 않는다 — 역할을 바꾸면 새 기준선 */
    @Enumerated(EnumType.STRING)
    @ColumnDefault("'BASELINE'")
    @Column(name = "judgment_role", nullable = false, length = 30)
    private JudgmentRole judgmentRole = JudgmentRole.BASELINE;

    /** 이 문서를 넣은 근거 한 줄 (기준선 AI 추천 또는 사람이 고친 것). 예전 기준선은 비어 있다 */
    @Column(name = "selection_reason", length = 500)
    private String selectionReason;

    public BaselineDocument withSelectionReason(String reason) {
        this.selectionReason = reason == null || reason.isBlank() ? null : reason.strip();
        return this;
    }

    public static BaselineDocument create(Baseline baseline, DocumentVersion documentVersion) {
        return create(baseline, documentVersion, JudgmentRole.BASELINE);
    }

    public static BaselineDocument create(Baseline baseline, DocumentVersion documentVersion, JudgmentRole judgmentRole) {
        BaselineDocument baselineDocument = new BaselineDocument();
        baselineDocument.baseline = baseline;
        baselineDocument.documentVersion = documentVersion;
        baselineDocument.judgmentRole = judgmentRole == null ? JudgmentRole.BASELINE : judgmentRole;
        return baselineDocument;
    }
}
