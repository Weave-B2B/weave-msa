package com.weave.project.integration;

import java.util.*;

public interface ProjectChangeRequestGateway {
    Map<UUID, ChangeRequestCount> countChangeRequests(Collection<UUID> projectIds);
    long countReanalysisTargets(UUID baselineId);
    void notifyBaselineChanged(BaselineChangeNotice notice);
    /** 이 기준선들 중 변경 합의·판단 검토의 근거로 쓰인 것 (기준선 삭제 판단) */
    Set<UUID> baselinesUsedAsEvidence(Collection<UUID> baselineIds);
    record BaselineChangeNotice(UUID projectId, UUID previousBaselineId, UUID newBaselineId, Integer newBaselineVersionNo,
                                UUID changedBy, java.time.OffsetDateTime changedAt) {}
    record ChangeRequestCount(long openCount, long totalCount) {}
}
