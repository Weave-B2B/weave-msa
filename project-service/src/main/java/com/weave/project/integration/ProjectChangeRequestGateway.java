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
    /** openChangeCount: 끝나지 않은 요청 중 변경요청 수 (나머지는 문의·일정). 이전 change-service면 null */
    record ChangeRequestCount(long openCount, long totalCount, Long openChangeCount) {
        public ChangeRequestCount(long openCount, long totalCount) {
            this(openCount, totalCount, null);
        }
    }
}
