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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 커밋된 Agent 결과. 불변 행이며 현재 결과는 analysis_run_agent.current_result_id 포인터로 가리킨다. */
@Entity
@Table(name = "run_result")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RunResult {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "run_result_id", nullable = false, updatable = false)
    private UUID runResultId;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "result_id", nullable = false, updatable = false, length = 255)
    private String resultId;

    @Enumerated(EnumType.STRING)
    @Column(name = "agent_type", nullable = false, updatable = false, length = 10)
    private AgentType agentType;

    @Column(name = "result_revision", nullable = false, updatable = false)
    private int resultRevision;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_status", nullable = false, updatable = false, length = 20)
    private ResultExecutionStatus executionStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "upstream_result_ids", nullable = false, updatable = false, columnDefinition = "jsonb")
    private List<String> upstreamResultIds = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_payload", nullable = false, updatable = false, columnDefinition = "jsonb")
    private String resultPayload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** 사용자 수정으로 만들어진 결과일 때만 채워진다(원본 결과를 덮어쓰지 않고 새 revision으로 남긴다). */
    @Column(name = "edited_by", updatable = false)
    private UUID editedBy;

    @Column(name = "edited_from_result_id", updatable = false, length = 255)
    private String editedFromResultId;

    @Column(name = "edit_reason", updatable = false, columnDefinition = "text")
    private String editReason;

    public RunResult markEdit(UUID editedBy, String fromResultId, String reason) {
        this.editedBy = editedBy;
        this.editedFromResultId = fromResultId;
        this.editReason = reason;
        return this;
    }

    public static RunResult of(UUID runId, AgentType agentType, String resultId, int resultRevision,
                               ResultExecutionStatus executionStatus, List<String> upstream,
                               String resultPayload, OffsetDateTime now) {
        RunResult result = new RunResult();
        result.runId = runId;
        result.agentType = agentType;
        result.resultId = resultId;
        result.resultRevision = resultRevision;
        result.executionStatus = executionStatus;
        result.upstreamResultIds = new ArrayList<>(upstream);
        result.resultPayload = resultPayload;
        result.createdAt = now;
        return result;
    }
}
