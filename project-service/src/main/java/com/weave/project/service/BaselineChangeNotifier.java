package com.weave.project.service;
import com.weave.project.dto.BaselineChangedEvent;
import com.weave.project.integration.ProjectChangeRequestGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
@Component
@RequiredArgsConstructor
public class BaselineChangeNotifier {
    private final ProjectChangeRequestGateway gateway;
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onBaselineChanged(BaselineChangedEvent event) {
        if (event.fromAgreement() || event.previousBaselineId() == null) {
            return;
        }
        gateway.notifyBaselineChanged(new ProjectChangeRequestGateway.BaselineChangeNotice(
                event.projectId(), event.previousBaselineId(), event.newBaselineId(),
                event.newBaselineVersionNo(), event.changedBy(), event.changedAt()));
    }
}
