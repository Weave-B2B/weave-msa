package com.weave.common.ai.repository;

import com.weave.common.ai.entity.AiAnalysis;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AiAnalysisRepository extends JpaRepository<AiAnalysis, UUID> {
}
