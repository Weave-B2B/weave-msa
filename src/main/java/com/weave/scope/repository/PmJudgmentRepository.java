package com.weave.scope.repository;

import com.weave.scope.entity.PmJudgment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PmJudgmentRepository extends JpaRepository<PmJudgment, UUID> {
}
