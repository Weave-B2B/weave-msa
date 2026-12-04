package com.weave.project.dto;

import java.util.List;
import java.util.UUID;

/** Counts requests, not request items. Only accessible projects in the selected scope are included. */
public record ProjectHomeAttention(boolean available, Long needsReviewProjects,
        Long assignedReviewRequests, Long reanalysisRequests, List<Request> requests) {
    public record Request(UUID projectId, UUID changeRequestId, String title,
            boolean assignedToMe, boolean needsReview, boolean needsReanalysis) { }
    public static ProjectHomeAttention from(List<Request> requests) {
        return new ProjectHomeAttention(true,
                requests.stream().filter(Request::needsReview).map(Request::projectId).distinct().count(),
                requests.stream().filter(r -> r.needsReview() && r.assignedToMe()).count(),
                requests.stream().filter(Request::needsReanalysis).count(), List.copyOf(requests));
    }
    public static ProjectHomeAttention unavailable() {
        return new ProjectHomeAttention(false, null, null, null, List.of());
    }
}
