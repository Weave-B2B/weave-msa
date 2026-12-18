package com.weave.run.entity;

import com.weave.run.exception.RunErrorCode;
import com.weave.run.exception.RunStateException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * AI Server가 오케스트레이션하는 Run의 상태. Backend가 최종 영속 소유자이며 실행 순서는 정하지 않는다.
 * 모든 상태 변경은 state_revision을 1 올린다. 동시성은 호출자가 Run 행을 잠근 뒤(expectedRevision 검사) 변경한다.
 */
@Entity
@Table(name = "analysis_run")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AnalysisRun {

    @Id
    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "change_request_id", nullable = false, updatable = false)
    private UUID changeRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "run_status", nullable = false, length = 30)
    private RunStatus status;

    @Column(name = "state_revision", nullable = false)
    private long stateRevision;

    @Enumerated(EnumType.STRING)
    @Column(name = "pending_agent_type", length = 10)
    private AgentType pendingAgentType;

    @Column(name = "pending_target_result_id", length = 255)
    private String pendingTargetResultId;

    @Column(name = "pending_reason", columnDefinition = "text")
    private String pendingReason;

    @Column(name = "pending_kind", length = 20)
    private String pendingKind;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @OneToMany(mappedBy = "run", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<AnalysisRunAgent> agents = new ArrayList<>();

    public static AnalysisRun create(UUID projectId, UUID changeRequestId, UUID createdBy, OffsetDateTime now) {
        AnalysisRun run = new AnalysisRun();
        run.runId = UUID.randomUUID();
        run.projectId = projectId;
        run.changeRequestId = changeRequestId;
        run.status = RunStatus.QUEUED;
        run.stateRevision = 0;
        run.createdBy = createdBy;
        run.createdAt = now;
        run.updatedAt = now;
        for (AgentType type : AgentType.values()) {
            run.agents.add(AnalysisRunAgent.notStarted(run, type));
        }
        return run;
    }

    public AnalysisRunAgent agent(AgentType type) {
        return agents.stream().filter(a -> a.getAgentType() == type).findFirst()
                .orElseThrow(() -> new IllegalStateException("Run에 " + type + " 상태가 없습니다: " + runId));
    }

    public boolean hasPendingReview() {
        return pendingAgentType != null;
    }

    public void requireRevision(long expected) {
        if (expected != stateRevision) {
            throw new RunStateException(RunErrorCode.STATE_REVISION_CONFLICT,
                    "state_revision이 일치하지 않습니다. expected=" + expected + ", actual=" + stateRevision,
                    expected, stateRevision);
        }
    }

    /** Agent 실행 시작을 승인하고 RUNNING으로 전이한다(검증과 전이가 한 트랜잭션에서 원자적으로 일어난다). */
    public void startAgent(AgentType type, OffsetDateTime now) {
        if (status.isWaitingForUser() || hasPendingReview()) {
            throw invalid("사용자 검토/입력 대기 중에는 실행을 시작할 수 없습니다.");
        }
        AnalysisRunAgent target = agent(type);
        if (target.getStatus() == AgentStatus.RUNNING) {
            throw invalid(type.wire() + "는 이미 실행 중입니다.");
        }
        for (AgentType pre : type.prerequisites()) {
            AnalysisRunAgent dep = agent(pre);
            if (dep.getStatus() != AgentStatus.COMPLETED || dep.getCurrentResultId() == null || dep.isStale()) {
                throw invalid("선행 결과 " + pre.wire() + "가 없거나 stale입니다.");
            }
        }
        requireTransition(RunStatus.RUNNING);
        target.markRunning(now);
        status = RunStatus.RUNNING;
        touch(now);
    }

    /**
     * 실행 중인 Agent의 결과를 반영한다. 결과 행 저장은 호출자가 하고, 여기서는 상태만 바꾼다.
     *
     * @return 이 결과에 부여한 result_revision
     */
    public int applyCommit(AgentType type, String resultId, ResultExecutionStatus execution,
                           List<String> upstream, RunStatus requestedRunStatus, OffsetDateTime now) {
        AnalysisRunAgent target = agent(type);
        if (target.getStatus() != AgentStatus.RUNNING) {
            throw invalid(type.wire() + "가 실행 중이 아니어서 결과를 커밋할 수 없습니다.");
        }
        RunStatus nextStatus = execution == ResultExecutionStatus.FAILED ? RunStatus.FAILED : requestedRunStatus;
        requireTransition(nextStatus);

        int revision;
        if (execution == ResultExecutionStatus.COMPLETED) {
            List<String> expected = type.prerequisites().stream().map(p -> agent(p).getCurrentResultId()).toList();
            if (!expected.equals(upstream)) {
                throw invalid("upstream_result_ids가 선행 Agent의 현재 결과와 다릅니다. expected=" + expected);
            }
            revision = target.completeWith(resultId, upstream);
            markDownstreamStale(type);
        } else {
            revision = target.failWith();
        }
        status = nextStatus;
        clearPending();
        touch(now);
        return revision;
    }

    /**
     * 현재 결과를 사용자가 수정한 새 revision으로 교체한다. 대상은 현재 결과여야 하고 실행 중인 Agent는 수정할 수 없다.
     * 수정본은 대상의 upstream을 그대로 이어받는다. Run 상태는 바꾸지 않는다.
     *
     * @return 새 result_revision
     */
    public int applyEdit(AgentType type, String targetResultId, String newResultId,
                         List<String> targetUpstream, OffsetDateTime now) {
        AnalysisRunAgent target = agent(type);
        if (target.getStatus() == AgentStatus.RUNNING) {
            throw invalid(type.wire() + "가 실행 중이라 수정할 수 없습니다.");
        }
        if (target.getCurrentResultId() == null || !target.getCurrentResultId().equals(targetResultId)) {
            throw invalid("수정 대상이 현재 결과가 아닙니다: " + targetResultId);
        }
        int revision = target.completeWith(newResultId, targetUpstream);
        markDownstreamStale(type);
        touch(now);
        return revision;
    }

    /** 사용자 검토/입력 대기로 전환한다. 실행 중(RUNNING)인 Run에서만 가능하며 대기 정보는 다음 커밋·해제 때까지 남는다. */
    public void requestReview(AgentType type, String targetResultId, String reason, String kind, OffsetDateTime now) {
        RunStatus next = "INPUT".equals(kind) ? RunStatus.WAITING_INPUT : RunStatus.WAITING_PM_REVIEW;
        if (status != RunStatus.RUNNING || !status.canMoveTo(next)) {
            throw invalid(status + " 상태에서는 " + next + "(으)로 전환할 수 없습니다.");
        }
        status = next;
        pendingAgentType = type;
        pendingTargetResultId = targetResultId;
        pendingReason = reason;
        pendingKind = kind;
        touch(now);
    }

    /** PM 수정으로 Agent 3 결과가 교체될 때 현재 최종 검토 대상 결과 ID를 함께 갱신한다. */
    public void updatePendingReviewTarget(String targetResultId) {
        if (hasPendingReview()) {
            pendingTargetResultId = targetResultId;
        }
    }

    public void resolveReview(OffsetDateTime now) {
        resolveReview(now, RunStatus.RUNNING);
    }

    /**
     * 대기를 해제한다. 기본은 RUNNING으로 되돌리며 다음 실행 대상은 정하지 않는다(AI Runtime 몫).
     * target이 COMPLETED면(AI가 요청) 모든 Agent가 최신 COMPLETED일 때만 허용한다.
     */
    public void resolveReview(OffsetDateTime now, RunStatus target) {
        if (!hasPendingReview() || !status.isWaitingForUser()) {
            throw invalid("해제할 검토/입력 대기가 없습니다.");
        }
        if (target != RunStatus.RUNNING && target != RunStatus.COMPLETED) {
            throw invalid("대기 해제 후 상태는 RUNNING 또는 COMPLETED만 가능합니다: " + target);
        }
        requireTransition(RunStatus.RUNNING);
        if (target == RunStatus.COMPLETED
                && agents.stream().anyMatch(a -> a.getStatus() != AgentStatus.COMPLETED || a.isStale())) {
            throw invalid("모든 Agent가 최신 COMPLETED가 아니면 Run을 COMPLETED로 해제할 수 없습니다.");
        }
        status = target;
        clearPending();
        touch(now);
    }

    /** 입력 문서가 추가됐음을 알리기 위해 revision만 올린다(Agent 상태·결과는 바꾸지 않는다). */
    public void recordInput(OffsetDateTime now) {
        touch(now);
    }

    public void markAgentRunning(AgentType type, OffsetDateTime now) {
        agent(type).markRunning(now);
        status = RunStatus.RUNNING;
        touch(now);
    }

    public void completeUnchanged(AgentType type, OffsetDateTime now) {
        agent(type).completeUnchanged();
        touch(now);
    }

    public void markAgentStale(AgentType type) {
        AnalysisRunAgent target = agent(type);
        if (target.getCurrentResultId() != null) {
            target.markStale();
        }
    }

    public void markDownstreamAgentsStale(AgentType changed) {
        markDownstreamStale(changed);
    }

    public void setRunStatus(RunStatus newStatus) {
        this.status = newStatus;
    }

    public void clearPendingReview(OffsetDateTime now) {
        clearPending();
    }

    public void touchRevision(OffsetDateTime now) {
        touch(now);
    }

    /** 결과가 있는 하위 Agent만 stale로 표시한다. 결과와 포인터는 지우지 않는다. */
    private void markDownstreamStale(AgentType changed) {
        for (AnalysisRunAgent other : agents) {
            if (other.getAgentType().prerequisites().contains(changed) && other.getCurrentResultId() != null) {
                other.markStale();
            }
        }
    }

    private void clearPending() {
        pendingAgentType = null;
        pendingTargetResultId = null;
        pendingReason = null;
        pendingKind = null;
    }

    private void requireTransition(RunStatus target) {
        if (!status.canMoveTo(target)) {
            throw invalid(status + " -> " + target + " 전환은 허용되지 않습니다.");
        }
    }

    /** 대기·진행 중인 실행인지 (사람 입력을 기다리는 상태는 제외) */
    public boolean isActive() {
        return status == RunStatus.QUEUED || status == RunStatus.RUNNING;
    }

    /**
     * 변경 요청을 휴지통으로 옮길 때 대기·진행 중인 실행을 멈춘다. 실행 중 Agent와 Run을 FAILED로 둔다.
     * 늦게 도착한 결과는 Agent가 실행 중이 아니어서 커밋이 거절된다.
     *
     * @return 멈췄으면 true
     */
    public boolean cancelIfActive(OffsetDateTime now) {
        if (!isActive()) {
            return false;
        }
        agents.stream().filter(agent -> agent.getStatus() == AgentStatus.RUNNING).forEach(AnalysisRunAgent::cancel);
        status = RunStatus.FAILED;
        clearPending();
        touch(now);
        return true;
    }

    private void touch(OffsetDateTime now) {
        stateRevision += 1;
        updatedAt = now;
    }

    private static RunStateException invalid(String message) {
        return new RunStateException(RunErrorCode.INVALID_STATE_TRANSITION, message);
    }
}
