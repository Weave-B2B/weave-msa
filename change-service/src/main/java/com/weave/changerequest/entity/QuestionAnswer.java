package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * question_answer — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "question_answer", uniqueConstraints = @UniqueConstraint(
        name = "uk_question_answer_active_key",
        columnNames = {"review_version_id", "active_stable_question_key"}
))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class QuestionAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "question_answer_id", nullable = false, updatable = false)
    private UUID questionAnswerId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "review_version_id", nullable = false)
    private ReviewVersion reviewVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_item_id")
    private RequestItem requestItem;

    @Column(name = "question", nullable = false, columnDefinition = "text")
    private String question;

    @Column(name = "answer", columnDefinition = "text")
    private String answer;

    @Column(name = "question_status", nullable = false, length = 30)
    private String questionStatus;

    @Column(name = "answered_at")
    private OffsetDateTime answeredAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "stable_question_key", nullable = false)
    private UUID stableQuestionKey = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_question_answer_id",
            foreignKey = @ForeignKey(name = "fk_question_answer_previous"))
    private QuestionAnswer previousVersion;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "answered_by")
    private UUID answeredBy;

    @Column(name = "retired_at")
    private OffsetDateTime retiredAt;

    @Column(name = "retired_by")
    private UUID retiredBy;

    @Column(name = "retirement_reason", columnDefinition = "text")
    private String retirementReason;

    @Column(name = "active_stable_question_key", insertable = false, updatable = false,
            columnDefinition = "uuid generated always as (case when retired_at is null then stable_question_key else null end) stored")
    private UUID activeStableQuestionKey;

    public boolean current() {
        return retiredAt == null && (requestItem == null || !requestItem.retired());
    }

    public void retire(OffsetDateTime at, UUID actorId, String reason) {
        if (retiredAt == null) {
            retiredAt = at;
            retiredBy = actorId;
            retirementReason = reason;
        }
    }

    /** 새 행을 생성해 질문·답변의 이전 내용을 보존한다. */
    public static QuestionAnswer createVersion(
            ReviewVersion review, RequestItem item, QuestionAnswer previous,
            String question, String answer, OffsetDateTime at, UUID actorId
    ) {
        QuestionAnswer next = new QuestionAnswer();
        next.reviewVersion = review;
        next.requestItem = item;
        next.previousVersion = previous;
        next.stableQuestionKey = previous == null ? UUID.randomUUID() : previous.stableQuestionKey;
        next.question = question;
        next.answer = answer;
        next.questionStatus = answer == null ? "OPEN" : "ANSWERED";
        next.createdAt = at;
        next.createdBy = actorId;

        if (answer != null) {
            UUID oldItemId = previous == null || previous.requestItem == null
                    ? null : previous.requestItem.getRequestItemId();
            UUID newItemId = item == null ? null : item.getRequestItemId();
            boolean sameAnswerContext = previous != null
                    && java.util.Objects.equals(previous.question, question)
                    && java.util.Objects.equals(previous.answer, answer)
                    && java.util.Objects.equals(oldItemId, newItemId);
            next.answeredAt = sameAnswerContext ? previous.answeredAt : at;
            next.answeredBy = sameAnswerContext ? previous.answeredBy : actorId;
        }
        return next;
    }
}
