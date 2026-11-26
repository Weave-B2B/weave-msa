package com.weave.changerequest.service;

import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.change.integration.ChangeProjectGateway.BaselineChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;

/** 기준선 변경과 같은 트랜잭션에서 CR의 재분석 필요 여부만 변경한다. */
@Component
@RequiredArgsConstructor
public class BaselineChangedListener {

    private static final Set<String> CLOSED_STATUSES = Set.of("CLOSED", "CANCELLED");
    private final ChangeRequestRepository changeRequestRepository;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onBaselineChanged(BaselineChangedEvent event) {
        if (event.previousBaselineId() == null) {
            return;
        }
        changeRequestRepository.findCurrentBaselineTargetsForUpdate(
                event.projectId(), event.previousBaselineId(), CLOSED_STATUSES
        ).forEach(cr -> cr.markNeedsReanalysis());
    }
}
