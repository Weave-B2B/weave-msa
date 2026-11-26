package com.weave.run.repository;

import com.weave.run.entity.AnalysisRun;
import jakarta.persistence.LockModeType;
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
}
