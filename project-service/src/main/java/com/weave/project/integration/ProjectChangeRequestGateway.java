package com.weave.project.integration;

import java.util.*;

public interface ProjectChangeRequestGateway {
    Map<UUID, ChangeRequestCount> countChangeRequests(Collection<UUID> projectIds);
    long countReanalysisTargets(UUID baselineId);
    record ChangeRequestCount(long openCount, long totalCount) {}
}
