package com.weave.changerequest.service;

import com.weave.changerequest.entity.ProgressStatuses;
import com.weave.changerequest.repository.ChangeRequestRepository;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 기준선 변경에 따른 재분석 표시를 공용으로 수행한다. */
@Service
@RequiredArgsConstructor
public class ReanalysisMarker {
    private static final Set<String> CLOSED_STATUSES = Set.copyOf(ProgressStatuses.CLOSED_STATUSES);
    private final ChangeRequestRepository repository;

    @Transactional
    public long markForBaselineChange(UUID projectId, UUID previousBaselineId) {
        // 첫 기준선은 이전 기준선의 변경 요청이 없으므로 저장소를 조회하지 않는다.
        if (previousBaselineId == null) {
            return 0;
        }
        var targets = repository.findCurrentBaselineTargetsForUpdate(projectId, previousBaselineId, CLOSED_STATUSES);
        targets.forEach(target -> target.markNeedsReanalysis());
        return targets.size();
    }
}
