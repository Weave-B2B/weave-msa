package com.weave.run.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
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

/** Run 안의 Agent 한 개의 실행 상태. current_result_id/result_revision은 마지막 성공 커밋을 가리킨다. */
@Entity
@Table(name = "analysis_run_agent")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AnalysisRunAgent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "analysis_run_agent_id", nullable = false, updatable = false)
    private UUID analysisRunAgentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "run_id", nullable = false, updatable = false)
    private AnalysisRun run;

    @Enumerated(EnumType.STRING)
    @Column(name = "agent_type", nullable = false, length = 10, updatable = false)
    private AgentType agentType;

    @Enumerated(EnumType.STRING)
    @Column(name = "agent_status", nullable = false, length = 20)
    private AgentStatus status;

    @Column(name = "current_result_id", length = 255)
    private String currentResultId;

    @Column(name = "result_revision")
    private Integer resultRevision;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "upstream_result_ids", nullable = false, columnDefinition = "jsonb")
    private List<String> upstreamResultIds = new ArrayList<>();

    @Column(name = "stale", nullable = false)
    private boolean stale;

    @Column(name = "result_count", nullable = false)
    private int resultCount;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    static AnalysisRunAgent notStarted(AnalysisRun run, AgentType type) {
        AnalysisRunAgent agent = new AnalysisRunAgent();
        agent.run = run;
        agent.agentType = type;
        agent.status = AgentStatus.NOT_STARTED;
        return agent;
    }

    void markRunning(OffsetDateTime now) {
        this.status = AgentStatus.RUNNING;
        this.startedAt = now;
    }

    /** 새 성공 결과로 포인터를 옮긴다. 결과 revision은 Agent별로 1부터 증가한다. */
    int completeWith(String resultId, List<String> upstream) {
        this.resultCount += 1;
        this.status = AgentStatus.COMPLETED;
        this.currentResultId = resultId;
        this.resultRevision = this.resultCount;
        this.upstreamResultIds = new ArrayList<>(upstream);
        this.stale = false;
        return this.resultCount;
    }

    /** 실패한 시도도 revision을 소비하지만 기존 성공 결과 포인터는 유지한다. */
    /** 변경 요청 삭제로 실행을 멈춘다. 결과 revision은 늘리지 않는다 */
    void cancel() {
        this.status = AgentStatus.FAILED;
    }

    int failWith() {
        this.resultCount += 1;
        this.status = AgentStatus.FAILED;
        return this.resultCount;
    }

    void completeUnchanged() {
        this.status = AgentStatus.COMPLETED;
    }

    void markStale() {
        this.stale = true;
    }
}
