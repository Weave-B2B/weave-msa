package com.weave.project.integration;

import java.util.*;

public interface ProjectChangeRequestGateway {
    Map<UUID, ChangeRequestCount> countChangeRequests(Collection<UUID> projectIds);
    long countReanalysisTargets(UUID baselineId);
    void notifyBaselineChanged(BaselineChangeNotice notice);
    record BaselineChangeNotice(UUID projectId, UUID previousBaselineId, UUID newBaselineId, Integer newBaselineVersionNo,
                                UUID changedBy, java.time.OffsetDateTime changedAt) {}
    record ChangeRequestCount(long openCount, long totalCount) {}
}
