package com.weave.run.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 검토/입력 대기를 누가 어떤 결정으로 해제했는지 남기는 불변 감사 이력. */
@Entity
@Table(name = "run_review_resolution")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RunReviewResolution {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "run_review_resolution_id", nullable = false, updatable = false)
    private UUID runReviewResolutionId;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "operation_id", nullable = false, updatable = false, length = 255)
    private String operationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "agent_type", nullable = false, updatable = false, length = 10)
    private AgentType agentType;

    @Column(name = "kind", nullable = false, updatable = false, length = 20)
    private String kind;

    @Column(name = "target_result_id", updatable = false, length = 255)
    private String targetResultId;

    @Column(name = "decision", nullable = false, updatable = false, length = 20)
    private String decision;

    @Column(name = "resolved_by", nullable = false, updatable = false)
    private UUID resolvedBy;

    @Column(name = "comment", updatable = false, columnDefinition = "text")
    private String comment;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    public static RunReviewResolution of(UUID runId, String operationId, AgentType agentType, String kind,
                                         String targetResultId, String decision, UUID resolvedBy,
                                         String comment, OffsetDateTime now) {
        RunReviewResolution r = new RunReviewResolution();
        r.runId = runId;
        r.operationId = operationId;
        r.agentType = agentType;
        r.kind = kind;
        r.targetResultId = targetResultId;
        r.decision = decision;
        r.resolvedBy = resolvedBy;
        r.comment = comment;
        r.createdAt = now;
        return r;
    }
}
