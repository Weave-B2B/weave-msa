package com.weave.project.entity;

import com.weave.project.entity.enums.FindingHandlingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 문서 검토 문제 후보 (#127). AI 결과(agent·system)를 그대로 보관하고, 담당자 표시·메모만 바뀐다.
 * item_keys: 근거 항목 키 ["문서버전ID@v번호#항목ID", ...]
 */
@Entity
@Table(name = "document_review_finding")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DocumentReviewFinding {

    @Id
    @Column(name = "document_review_finding_id", nullable = false, updatable = false)
    private UUID documentReviewFindingId;

    @Column(name = "document_review_id", nullable = false)
    private UUID documentReviewId;

    @Column(name = "finding_no", nullable = false)
    private Integer findingNo;

    @Column(name = "finding_type", nullable = false, length = 30)
    private String findingType;

    @Column(name = "finding_source", nullable = false, length = 10)
    private String findingSource;

    @Column(name = "change_kind", length = 20)
    private String changeKind;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "explanation")
    private String explanation;

    @Column(name = "confidence", length = 10)
    private String confidence;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "item_keys", nullable = false, columnDefinition = "jsonb")
    private String itemKeys;

    @Enumerated(EnumType.STRING)
    @Column(name = "handling_status", nullable = false, length = 20)
    private FindingHandlingStatus handlingStatus;

    @Column(name = "handling_note")
    private String handlingNote;

    @Column(name = "handled_by")
    private UUID handledBy;

    @Column(name = "handled_at")
    private OffsetDateTime handledAt;

    public static DocumentReviewFinding of(UUID documentReviewId, int findingNo, String type, String source, String changeKind,
                                           String title, String explanation, String confidence, String itemKeys) {
        DocumentReviewFinding f = new DocumentReviewFinding();
        f.documentReviewFindingId = UUID.randomUUID();
        f.documentReviewId = documentReviewId;
        f.findingNo = findingNo;
        f.findingType = type;
        f.findingSource = source;
        f.changeKind = changeKind;
        f.title = title;
        f.explanation = explanation;
        f.confidence = confidence;
        f.itemKeys = itemKeys;
        f.handlingStatus = FindingHandlingStatus.UNREVIEWED;
        return f;
    }

    /** 같은 조합을 다시 검토했을 때, 같은 근거를 가리키는 이전 후보의 담당자 확인을 이어 붙인다 */
    public void carryHandlingFrom(DocumentReviewFinding previous) {
        if (previous.handlingStatus == null || previous.handlingStatus == FindingHandlingStatus.UNREVIEWED) {
            return;
        }
        this.handlingStatus = previous.handlingStatus;
        String carried = "이전 검토에서 이어 옴";
        this.handlingNote = previous.handlingNote == null || previous.handlingNote.isBlank() ? carried : carried + " · " + previous.handlingNote;
        if (this.handlingNote.length() > 2000) {
            this.handlingNote = this.handlingNote.substring(0, 2000);
        }
        this.handledBy = previous.handledBy;
        this.handledAt = previous.handledAt;
    }

    public void handle(FindingHandlingStatus status, String note, UUID memberId, OffsetDateTime now) {
        this.handlingStatus = status;
        this.handlingNote = note;
        this.handledBy = memberId;
        this.handledAt = now;
    }
}
