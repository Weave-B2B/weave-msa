package com.weave.changerequest.service;

import com.weave.change.integration.ChangeProjectGateway.BaselineChangedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;


/** 기준선 변경과 같은 트랜잭션에서 CR의 재분석 필요 여부만 변경한다. */
@Component
public class BaselineChangedListener {

    private final ReanalysisMarker marker;

    public BaselineChangedListener(ReanalysisMarker marker) {
        this.marker = marker;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onBaselineChanged(BaselineChangedEvent event) {
        marker.markForBaselineChange(event.projectId(), event.previousBaselineId());
    }
}
