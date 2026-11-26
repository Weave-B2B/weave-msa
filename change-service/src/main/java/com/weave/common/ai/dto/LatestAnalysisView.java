package com.weave.common.ai.dto;

import java.util.UUID;

/** Latest status may be in-progress while latestCompleted retains the prior usable result. */
public record LatestAnalysisView(UUID reviewVersionId, String latestStatus, AiAnalysisView latestCompleted) {
}
