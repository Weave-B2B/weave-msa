package com.weave.run.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weave.run.exception.RunErrorCode;
import com.weave.run.exception.RunStateException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AnalysisRunTest {

    private final OffsetDateTime now = OffsetDateTime.parse("2026-01-01T00:00:00Z");

    private AnalysisRun newRun() {
        return AnalysisRun.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), now);
    }

    private void runAgent(AnalysisRun run, AgentType type, String resultId) {
        run.startAgent(type, now);
        List<String> upstream = type.prerequisites().stream().map(p -> run.agent(p).getCurrentResultId()).toList();
        run.applyCommit(type, resultId, ResultExecutionStatus.COMPLETED, upstream, RunStatus.RUNNING, now);
    }

    private RunErrorCode codeOf(Runnable action) {
        try {
            action.run();
        } catch (RunStateException e) {
            return (RunErrorCode) e.getErrorCode();
        }
        return null;
    }

    @Test
    @DisplayName("새 Run은 revision 0, QUEUED, Agent 1~3 모두 NOT_STARTED")
    void newRun_initialState() {
        AnalysisRun run = newRun();
        assertThat(run.getStatus()).isEqualTo(RunStatus.QUEUED);
        assertThat(run.getStateRevision()).isZero();
        assertThat(run.getAgents()).extracting(AnalysisRunAgent::getStatus).containsOnly(AgentStatus.NOT_STARTED);
        assertThat(run.getAgents()).hasSize(3);
    }

    @Test
    @DisplayName("start는 RUNNING으로 전이하고 revision을 1 올린다")
    void start_movesToRunning() {
        AnalysisRun run = newRun();
        run.startAgent(AgentType.AGENT1, now);
        assertThat(run.getStatus()).isEqualTo(RunStatus.RUNNING);
        assertThat(run.agent(AgentType.AGENT1).getStatus()).isEqualTo(AgentStatus.RUNNING);
        assertThat(run.getStateRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("이미 RUNNING인 Agent는 다시 시작할 수 없다")
    void start_rejectsAlreadyRunning() {
        AnalysisRun run = newRun();
        run.startAgent(AgentType.AGENT1, now);
        assertThat(codeOf(() -> run.startAgent(AgentType.AGENT1, now))).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
        assertThat(run.getStateRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("선행 결과가 없으면 Agent2를 시작할 수 없다")
    void start_requiresPrerequisite() {
        AnalysisRun run = newRun();
        assertThat(codeOf(() -> run.startAgent(AgentType.AGENT2, now))).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("COMPLETED 커밋은 포인터·revision을 갱신하고 revision은 1부터 증가한다")
    void commit_completedUpdatesPointer() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "r1");
        AnalysisRunAgent a1 = run.agent(AgentType.AGENT1);
        assertThat(a1.getStatus()).isEqualTo(AgentStatus.COMPLETED);
        assertThat(a1.getCurrentResultId()).isEqualTo("r1");
        assertThat(a1.getResultRevision()).isEqualTo(1);
        runAgent(run, AgentType.AGENT1, "r1b");
        assertThat(a1.getResultRevision()).isEqualTo(2);
    }

    @Test
    @DisplayName("FAILED 커밋은 기존 성공 결과 포인터를 유지하고 Run을 FAILED로 만든다")
    void commit_failedKeepsPointer() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "r1");
        run.startAgent(AgentType.AGENT1, now);
        run.applyCommit(AgentType.AGENT1, "r2", ResultExecutionStatus.FAILED, List.of(), RunStatus.RUNNING, now);
        AnalysisRunAgent a1 = run.agent(AgentType.AGENT1);
        assertThat(a1.getStatus()).isEqualTo(AgentStatus.FAILED);
        assertThat(a1.getCurrentResultId()).isEqualTo("r1");
        assertThat(run.getStatus()).isEqualTo(RunStatus.FAILED);
    }

    @Test
    @DisplayName("RUNNING이 아닌 Agent의 커밋은 거부된다")
    void commit_requiresRunning() {
        AnalysisRun run = newRun();
        assertThat(codeOf(() -> run.applyCommit(AgentType.AGENT1, "r1", ResultExecutionStatus.COMPLETED,
                List.of(), RunStatus.RUNNING, now))).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("upstream_result_ids가 선행 Agent의 현재 결과와 다르면 거부된다")
    void commit_requiresUpstreamEquality() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "r1");
        run.startAgent(AgentType.AGENT2, now);
        assertThat(codeOf(() -> run.applyCommit(AgentType.AGENT2, "r2", ResultExecutionStatus.COMPLETED,
                List.of("other"), RunStatus.RUNNING, now))).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("상위 Agent 재커밋은 결과가 있는 하위 Agent만 stale로 만든다")
    void commit_marksDownstreamStale() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "a1-1");
        runAgent(run, AgentType.AGENT2, "a2-1");
        assertThat(run.agent(AgentType.AGENT2).isStale()).isFalse();

        runAgent(run, AgentType.AGENT1, "a1-2");
        assertThat(run.agent(AgentType.AGENT2).isStale()).isTrue();
        assertThat(run.agent(AgentType.AGENT3).isStale()).isFalse();
        assertThat(run.agent(AgentType.AGENT2).getCurrentResultId()).isEqualTo("a2-1");
        assertThat(codeOf(() -> run.startAgent(AgentType.AGENT3, now))).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("Agent2를 다시 돌려 커밋하면 stale이 해제된다")
    void rerun_clearsStale() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "a1-1");
        runAgent(run, AgentType.AGENT2, "a2-1");
        runAgent(run, AgentType.AGENT1, "a1-2");
        runAgent(run, AgentType.AGENT2, "a2-2");
        assertThat(run.agent(AgentType.AGENT2).isStale()).isFalse();
    }

    @Test
    @DisplayName("허용되지 않은 Run 상태 전이 요청은 거부된다")
    void commit_rejectsInvalidRunTransition() {
        AnalysisRun run = newRun();
        run.startAgent(AgentType.AGENT1, now);
        assertThat(codeOf(() -> run.applyCommit(AgentType.AGENT1, "r1", ResultExecutionStatus.COMPLETED,
                List.of(), RunStatus.QUEUED, now))).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("revision이 다르면 expected/actual을 담아 충돌한다")
    void requireRevision_conflict() {
        AnalysisRun run = newRun();
        assertThatThrownBy(() -> run.requireRevision(5))
                .isInstanceOfSatisfying(RunStateException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(RunErrorCode.STATE_REVISION_CONFLICT);
                    assertThat(e.getExpectedStateRevision()).isEqualTo(5);
                    assertThat(e.getActualStateRevision()).isZero();
                });
    }

    @Test
    @DisplayName("수정은 새 revision을 만들고 포인터를 옮기며 결과가 있는 하위 Agent를 stale로 만든다")
    void edit_createsNewRevision() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "a1-1");
        runAgent(run, AgentType.AGENT2, "a2-1");
        long before = run.getStateRevision();
        int revision = run.applyEdit(AgentType.AGENT1, "a1-1", "a1-edit", List.of(), now);
        assertThat(revision).isEqualTo(2);
        assertThat(run.agent(AgentType.AGENT1).getCurrentResultId()).isEqualTo("a1-edit");
        assertThat(run.agent(AgentType.AGENT2).isStale()).isTrue();
        assertThat(run.getStateRevision()).isEqualTo(before + 1);
        assertThat(run.getStatus()).isEqualTo(RunStatus.RUNNING);
    }

    @Test
    @DisplayName("현재 결과가 아니거나 실행 중인 Agent는 수정할 수 없다")
    void edit_rejections() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "a1-1");
        assertThat(codeOf(() -> run.applyEdit(AgentType.AGENT1, "old", "x", List.of(), now)))
                .isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
        run.startAgent(AgentType.AGENT1, now);
        assertThat(codeOf(() -> run.applyEdit(AgentType.AGENT1, "a1-1", "x", List.of(), now)))
                .isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("PM 검토와 입력 대기는 서로 다른 Run 상태이며 pending 정보를 남긴다")
    void requestReview_kinds() {
        AnalysisRun pm = newRun();
        pm.startAgent(AgentType.AGENT1, now);
        pm.requestReview(AgentType.AGENT1, null, "검토 필요", "PM_REVIEW", now);
        assertThat(pm.getStatus()).isEqualTo(RunStatus.WAITING_PM_REVIEW);
        assertThat(pm.hasPendingReview()).isTrue();

        AnalysisRun input = newRun();
        input.startAgent(AgentType.AGENT1, now);
        input.requestReview(AgentType.AGENT1, null, "입력 필요", "INPUT", now);
        assertThat(input.getStatus()).isEqualTo(RunStatus.WAITING_INPUT);
    }

    @Test
    @DisplayName("RUNNING이 아닌 Run은 검토 대기로 전환할 수 없다")
    void requestReview_requiresRunning() {
        AnalysisRun run = newRun();
        assertThat(codeOf(() -> run.requestReview(AgentType.AGENT1, null, "x", "PM_REVIEW", now)))
                .isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("대기 중에는 Agent를 시작할 수 없다")
    void waiting_blocksStart() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "a1-1");
        run.startAgent(AgentType.AGENT2, now);
        run.requestReview(AgentType.AGENT2, null, "검토", "PM_REVIEW", now);
        assertThat(codeOf(() -> run.startAgent(AgentType.AGENT3, now)))
                .isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("대기 해제는 RUNNING으로 되돌리고 pending을 비우며 revision을 올린다")
    void resolveReview_returnsToRunning() {
        AnalysisRun run = newRun();
        run.startAgent(AgentType.AGENT1, now);
        run.requestReview(AgentType.AGENT1, null, "검토", "PM_REVIEW", now);
        long before = run.getStateRevision();
        run.resolveReview(now);
        assertThat(run.getStatus()).isEqualTo(RunStatus.RUNNING);
        assertThat(run.hasPendingReview()).isFalse();
        assertThat(run.getStateRevision()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("대기 중이 아니면 해제할 수 없다")
    void resolveReview_requiresWaiting() {
        AnalysisRun run = newRun();
        run.startAgent(AgentType.AGENT1, now);
        assertThat(codeOf(() -> run.resolveReview(now))).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("모든 Agent가 최신 COMPLETED가 아니면 COMPLETED로 해제할 수 없고, 맞으면 COMPLETED가 된다")
    void resolveReview_toCompleted_requiresAllAgentsCurrent() {
        AnalysisRun run = newRun();
        run.startAgent(AgentType.AGENT1, now);
        run.requestReview(AgentType.AGENT1, null, "검토", "PM_REVIEW", now);
        assertThat(codeOf(() -> run.resolveReview(now, RunStatus.COMPLETED)))
                .isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
        assertThat(run.getStatus()).isEqualTo(RunStatus.WAITING_PM_REVIEW);
        assertThat(codeOf(() -> run.resolveReview(now, RunStatus.FAILED)))
                .isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("모든 Agent가 최신 COMPLETED이면 검토 해제와 함께 Run이 COMPLETED가 된다")
    void resolveReview_toCompleted_whenAllAgentsCurrent() {
        AnalysisRun run = newRun();
        runAgent(run, AgentType.AGENT1, "r1");
        runAgent(run, AgentType.AGENT2, "r2");
        runAgent(run, AgentType.AGENT3, "r3");
        run.requestReview(AgentType.AGENT3, "r3", "검토", "PM_REVIEW", now);
        run.resolveReview(now, RunStatus.COMPLETED);
        assertThat(run.getStatus()).isEqualTo(RunStatus.COMPLETED);
        assertThat(run.hasPendingReview()).isFalse();
    }

    @Test
    @DisplayName("변경 요청 삭제: 진행 중 Run을 멈추면 실행 중 Agent·Run이 FAILED가 되고 늦은 결과 커밋은 거절된다")
    void cancelIfActive_stopsRunningAgentAndRejectsLateResult() {
        AnalysisRun run = newRun();
        run.startAgent(AgentType.AGENT1, now);
        long revision = run.getStateRevision();

        assertThat(run.cancelIfActive(now)).isTrue();

        assertThat(run.getStatus()).isEqualTo(RunStatus.FAILED);
        assertThat(run.agent(AgentType.AGENT1).getStatus()).isEqualTo(AgentStatus.FAILED);
        assertThat(run.getStateRevision()).isEqualTo(revision + 1);
        assertThat(codeOf(() -> run.applyCommit(AgentType.AGENT1, "late", ResultExecutionStatus.COMPLETED,
                List.of(), RunStatus.RUNNING, now))).isEqualTo(RunErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    @DisplayName("변경 요청 삭제: 사람 입력을 기다리는 Run은 멈추지 않는다")
    void cancelIfActive_keepsWaitingRun() {
        AnalysisRun run = newRun();
        run.startAgent(AgentType.AGENT1, now);
        run.applyCommit(AgentType.AGENT1, "r1", ResultExecutionStatus.COMPLETED, List.of(), RunStatus.WAITING_INPUT, now);

        assertThat(run.cancelIfActive(now)).isFalse();
        assertThat(run.getStatus()).isEqualTo(RunStatus.WAITING_INPUT);
    }
}
