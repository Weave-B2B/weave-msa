package com.weave.common.ai.repository;

import com.weave.common.ai.entity.AiAnalysis;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AiAnalysisRepository extends JpaRepository<AiAnalysis, UUID> {
    List<AiAnalysis> findAllByReviewVersionIdInAndAnalysisTypeOrderByAnalysisCreatedAtDesc(
            Collection<UUID> reviewVersionIds, String analysisType);
}
