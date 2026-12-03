package com.weave.changerequest.service;

import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.repository.ReviewVersionRepository;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 프로젝트 서비스의 기준선 삭제 판단용: 변경 합의나 판단 검토가 근거로 쓴 기준선을 알려 준다. */
@Service
@Transactional(readOnly = true)
public class BaselineEvidenceUsage {
    private final AgreementFacade agreementFacade;
    private final ReviewVersionRepository reviewVersionRepository;

    public BaselineEvidenceUsage(AgreementFacade agreementFacade, ReviewVersionRepository reviewVersionRepository) {
        this.agreementFacade = agreementFacade;
        this.reviewVersionRepository = reviewVersionRepository;
    }

    public Set<UUID> usedBaselineIds(Collection<UUID> baselineIds) {
        if (baselineIds == null || baselineIds.isEmpty()) {
            return Set.of();
        }
        Set<UUID> used = new HashSet<>(agreementFacade.baselineIdsUsedByAgreements(baselineIds));
        used.addAll(reviewVersionRepository.findUsedBaselineIds(baselineIds));
        return used;
    }
}
