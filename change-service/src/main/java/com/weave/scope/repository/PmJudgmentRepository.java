package com.weave.scope.repository;

import com.weave.scope.entity.PmJudgment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PmJudgmentRepository extends JpaRepository<PmJudgment, UUID> {

    // 판단 이력: 최신순. 같은 시각이면 ID로 순서를 고정한다 (판단 번호가 매번 같게 나오도록)
    List<PmJudgment> findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(UUID requestItemId);

    // 요청 항목마다 가장 최근 판단 1건 (C-10과 같은 기준: judged_at, 같으면 pm_judgment_id). 판단이 없는 항목은 결과에 없다
    @Query(value = """
            select distinct on (request_item_id) *
            from pm_judgment
            where request_item_id in (:requestItemIds)
            order by request_item_id, judged_at desc, pm_judgment_id desc
            """, nativeQuery = true)
    List<PmJudgment> findLatestByRequestItemIds(@Param("requestItemIds") Collection<UUID> requestItemIds);
}
