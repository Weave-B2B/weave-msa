package com.weave.scope.repository;

import com.weave.scope.entity.PmJudgment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PmJudgmentRepository extends JpaRepository<PmJudgment, UUID> {

    // 판단 이력: 최신순. 같은 시각이면 ID로 순서를 고정한다 (판단 번호가 매번 같게 나오도록)
    List<PmJudgment> findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(UUID requestItemId);
}
