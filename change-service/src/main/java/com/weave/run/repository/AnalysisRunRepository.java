package com.weave.run.repository;

import com.weave.run.entity.AnalysisRun;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnalysisRunRepository extends JpaRepository<AnalysisRun, UUID> {

    /** Run·Agent 상태를 한 쿼리로 읽어 일관된 스냅샷을 만든다. */
    @EntityGraph(attributePaths = "agents")
    @Query("select r from AnalysisRun r where r.runId = :runId")
    Optional<AnalysisRun> findSnapshot(@Param("runId") UUID runId);

    /** 쓰기용. Run 행을 잠가 같은 Run의 동시 변경을 직렬화한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AnalysisRun r where r.runId = :runId")
    Optional<AnalysisRun> findForUpdate(@Param("runId") UUID runId);

    Optional<AnalysisRun> findByChangeRequestId(UUID changeRequestId);

    /** 변경 요청 삭제 시 실행을 멈추기 위해 잠근다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = "agents")
    @Query("select r from AnalysisRun r where r.changeRequestId = :changeRequestId")
    Optional<AnalysisRun> findForUpdateByChangeRequestId(@Param("changeRequestId") UUID changeRequestId);

    /** 목록 카드 항목 번호용: 변경 요청들의 Run과 Agent 상태 */
    @EntityGraph(attributePaths = "agents")
    @Query("select r from AnalysisRun r where r.changeRequestId in :changeRequestIds")
    List<AnalysisRun> findWithAgentsByChangeRequestIds(@Param("changeRequestIds") Collection<UUID> changeRequestIds);

    /** 변경 요청별 실행 상태 (목록 표시용) */
    @Query("select r.changeRequestId as changeRequestId, r.status as status from AnalysisRun r where r.changeRequestId in :changeRequestIds")
    List<RunStatusView> findStatuses(@Param("changeRequestIds") Collection<UUID> changeRequestIds);

    /**
     * 실행 상태는 진행(QUEUED·RUNNING)이지만 AI가 보류 사유(hold_reason)를 남기고 멈춘 변경 요청.
     * 판단·공수 확정이나 확인을 기다리는 상태로, 실제 분석 중이 아니다.
     */
    @Query(value = """
            select r.change_request_id from analysis_run r
            join run_coordination c on c.run_id = r.run_id
            where r.change_request_id in (:changeRequestIds)
              and r.run_status in ('QUEUED', 'RUNNING')
              and coalesce(c.coordination_state ->> 'hold_reason', '') <> ''
            """, nativeQuery = true)
    List<UUID> findHeldChangeRequestIds(@Param("changeRequestIds") Collection<UUID> changeRequestIds);

    interface RunStatusView {
        UUID getChangeRequestId();
        com.weave.run.entity.RunStatus getStatus();
    }
}
