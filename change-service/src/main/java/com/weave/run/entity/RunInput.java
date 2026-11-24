package com.weave.run.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Run 입력 문서(불변). 같은 kind의 새 입력은 input_revision을 올려 추가한다. */
@Entity
@Table(name = "run_input")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RunInput {

    public static final String REQUEST_INPUT = "REQUEST_INPUT";
    public static final String PM_REVIEW = "PM_REVIEW";
    public static final String CALCULATION_CONTEXT = "CALCULATION_CONTEXT";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "run_input_id", nullable = false, updatable = false)
    private UUID runInputId;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "kind", nullable = false, updatable = false, length = 40)
    private String kind;

    @Column(name = "input_revision", nullable = false, updatable = false)
    private int inputRevision;

    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "submitted_by", nullable = false, updatable = false)
    private UUID submittedBy;

    @Column(name = "operation_id", updatable = false, length = 255)
    private String operationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    public static RunInput of(UUID runId, String kind, int inputRevision, String payload, UUID submittedBy,
                              String operationId, OffsetDateTime now) {
        RunInput i = new RunInput();
        i.runId = runId;
        i.kind = kind;
        i.inputRevision = inputRevision;
        i.payload = payload;
        i.submittedBy = submittedBy;
        i.operationId = operationId;
        i.createdAt = now;
        return i;
    }
}
