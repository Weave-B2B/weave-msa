package com.weave.integration.change;

import com.weave.change.integration.ChangeProjectGateway.BaselineChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 원본 이벤트를 같은 트랜잭션 안에서 전달한다. 수신 측 BEFORE_COMMIT 시점은 유지된다. */
@Component
@RequiredArgsConstructor
public class BaselineChangedEventBridge {
    private final ApplicationEventPublisher events;

    @EventListener
    public void onBaselineChanged(com.weave.project.dto.BaselineChangedEvent source) {
        events.publishEvent(new BaselineChangedEvent(source.projectId(), source.previousBaselineId(),
                source.newBaselineId(), source.newBaselineVersionNo(), source.changedBy(), source.changedAt()));
    }
}
