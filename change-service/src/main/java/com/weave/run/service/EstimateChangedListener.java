package com.weave.run.service;

import com.weave.estimate.dto.EstimateChanged;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class EstimateChangedListener {
    private final RunCoordinationService coordination;

    @EventListener
    public void onChanged(EstimateChanged change) {
        coordination.applyEstimateEdit(change.reviewVersionId(), change.actorMemberId(), change.reason(),
                change.expectedInputHash(), change.pricingOnly());
    }
}
