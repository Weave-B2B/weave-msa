package com.weave.scope.repository;

import com.weave.scope.entity.JudgmentEvidence;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JudgmentEvidenceRepository extends JpaRepository<JudgmentEvidence, UUID> {

    // 여러 판단의 선택 근거를 한 번에 조회 (판단마다 따로 조회하는 N+1 방지)
    @Query("""
            select je from JudgmentEvidence je
            join fetch je.itemEvidence ie
            where je.pmJudgment.pmJudgmentId in :pmJudgmentIds
            order by ie.createdAt asc, ie.itemEvidenceId asc
            """)
    List<JudgmentEvidence> findAllWithEvidenceByPmJudgmentIds(@Param("pmJudgmentIds") Collection<UUID> pmJudgmentIds);
}
