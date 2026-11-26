package com.weave.integration.change;

import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.service.BaselineChangedListener;
import com.weave.changerequest.service.ReanalysisMarker;
import com.weave.project.dto.BaselineChangedEvent;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListenerFactory;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** 실제 Spring 이벤트·트랜잭션 동기화로 BEFORE_COMMIT과 실패 전파를 확인한다. DB 쓰기는 없다. */
class BaselineChangedEventBridgeTest {
    private final ChangeRequestRepository requests = mock(ChangeRequestRepository.class);
    private final BaselineChangedEvent source = new BaselineChangedEvent(UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), 2, UUID.randomUUID(), OffsetDateTime.now());

    private AnnotationConfigApplicationContext context() {
        var context = new AnnotationConfigApplicationContext();
        context.registerBean(TransactionalEventListenerFactory.class);
        context.registerBean(BaselineChangedListener.class, () -> new BaselineChangedListener(new ReanalysisMarker(requests)));
        context.registerBean(BaselineChangedEventBridge.class, () -> new BaselineChangedEventBridge(context));
        context.refresh();
        return context;
    }

    @Test
    void reanalysisIsMarkedBeforeTheOriginalTransactionCommits() {
        var request = mock(ChangeRequest.class);
        when(requests.findCurrentBaselineTargetsForUpdate(source.projectId(), source.previousBaselineId(),
                Set.of("CLOSED", "CANCELLED"))).thenReturn(List.of(request));
        var manager = new RecordingTransactionManager();
        try (var context = context()) {
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                context.publishEvent(source);
                verifyNoInteractions(request);
                assertThat(manager.committed).isFalse();
            });
        }
        verify(request).markNeedsReanalysis();
        assertThat(manager.committed).isTrue();
        assertThat(manager.rolledBack).isFalse();
    }

    @Test
    void listenerFailurePreventsTheOriginalCommit() {
        var failure = new IllegalStateException("reanalysis failed");
        when(requests.findCurrentBaselineTargetsForUpdate(any(), any(), any())).thenThrow(failure);
        var manager = new RecordingTransactionManager();
        try (var context = context()) {
            assertThatThrownBy(() -> new TransactionTemplate(manager)
                    .executeWithoutResult(status -> context.publishEvent(source))).isSameAs(failure);
        }
        assertThat(manager.committed).isFalse();
        assertThat(manager.rolledBack).isTrue();
    }

    private static class RecordingTransactionManager extends AbstractPlatformTransactionManager {
        boolean committed;
        boolean rolledBack;
        protected Object doGetTransaction() { return new Object(); }
        protected void doBegin(Object transaction, TransactionDefinition definition) {}
        protected void doCommit(DefaultTransactionStatus status) { committed = true; }
        protected void doRollback(DefaultTransactionStatus status) { rolledBack = true; }
    }
}
