package com.weave.common.ai.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AiAnalysisSummary(UUID aiAnalysisId, UUID reviewVersionId, String analysisType, String analysisStatus,
                                UUID requestedBy, OffsetDateTime requestedAt, OffsetDateTime completedAt) {
}
