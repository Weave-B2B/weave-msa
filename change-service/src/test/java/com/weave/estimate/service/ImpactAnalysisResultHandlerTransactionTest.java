package com.weave.estimate.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.entity.AiAnalysis;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.ai.facade.AiResultHandler;
import com.weave.common.ai.repository.AiAnalysisRepository;
import com.weave.common.ai.service.AiAnalysisService;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.estimate.entity.EstimateLine;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.repository.EstimateLineRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Real service proxies and REQUIRED propagation; repositories are mocked, no database connection. */
class ImpactAnalysisResultHandlerTransactionTest {
    private final UUID reviewId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID itemId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID analysisId = UUID.randomUUID();
    private final Clock clock = Clock.systemUTC();
    private final ObjectMapper mapper = new ObjectMapper();
    private final EstimateLineRepository lines = mock(EstimateLineRepository.class);
    private final ChangeRequestFacade requests = mock(ChangeRequestFacade.class);
    private final EstimateAuthorizationGateway access = mock(EstimateAuthorizationGateway.class);
    private final EstimateProjectGateway projects = mock(EstimateProjectGateway.class);
    private final MemoryTransactionManager transactions = new MemoryTransactionManager();
    private final AiAnalysis analysis = AiAnalysis.queued(reviewId, "IMPACT", "{}", "hash", actorId, OffsetDateTime.now(clock));
    private final EstimateService estimates;
    private final AiAnalysisService analyses;

    ImpactAnalysisResultHandlerTransactionTest() {
        when(requests.getReviewContext(reviewId)).thenReturn(new ReviewContext(reviewId, projectId, UUID.randomUUID()));
        when(requests.getReviewItems(reviewId)).thenReturn(new ReviewItemsResponse(reviewId, UUID.randomUUID(), projectId, null,
                List.of(), List.of(new ReviewItemsResponse.Item(itemId, itemId, "task", "function", null, null, null, "AI"))));
        estimates = proxy(new EstimateService(lines, null, projects, requests, access, null, clock, null));
        AiAnalysisRepository repository = mock(AiAnalysisRepository.class);
        ReflectionTestUtils.setField(analysis, "aiAnalysisId", analysisId);
        when(repository.findById(analysisId)).thenReturn(Optional.of(analysis));
        List<AiResultHandler> handlers = new ArrayList<>();
        analyses = proxy(new AiAnalysisService(repository, clock, mapper, handlers, null));
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("aiFacade", new AiAnalysisFacade(analyses));
        handlers.add(new ImpactAnalysisResultHandler(beans.getBeanProvider(AiAnalysisFacade.class), estimates));
    }

    private void protect(boolean confirmed) {
        when(lines.existsByRequestItemIdInAndEstimateStatus(any(), eq("CONFIRMED"))).thenReturn(confirmed);
        if (!confirmed) {
            EstimateLine edited = mock(EstimateLine.class);
            when(edited.getEstimateEditReason()).thenReturn("PM edited");
            when(lines.findByRequestItemIdInAndEstimateStatus(any(), eq("DRAFT"))).thenReturn(List.of(edited));
        }
    }

    private ObjectNode output() {
        ObjectNode output = mapper.createObjectNode();
        output.put("status", "NOT_REQUIRED");
        output.putArray("estimates");
        return output;
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void protectedCandidateCompletesWithoutMarkingSharedTransactionRollbackOnly(boolean confirmed) throws Exception {
        protect(confirmed);
        analyses.complete(analysisId, output());

        assertThat(transactions.commits).isEqualTo(1);
        assertThat(transactions.rollbacks).isZero();
        assertThat(analysis.getAnalysisStatus()).isEqualTo("COMPLETED");
        var stored = mapper.readTree(analysis.getResult());
        assertThat(stored.path("status").asText()).isEqualTo("NOT_REQUIRED");
        assertThat(stored.path("estimate_application").path("status").asText())
                .isEqualTo(confirmed ? "PRESERVED_CONFIRMED" : "PRESERVED_PM_EDIT");
        verify(lines, never()).deleteByRequestItemIdInAndEstimateStatus(any(), any());
        verify(lines, never()).saveAll(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void supervisorSyncStillRejectsProtectedLines(boolean confirmed) {
        protect(confirmed);
        assertThatThrownBy(() -> estimates.syncEstimateLinesFromAgent3(reviewId, output(), actorId))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getErrorCode()).isEqualTo(
                        confirmed ? EstimateErrorCode.LINE_ALREADY_CONFIRMED : EstimateErrorCode.LINE_ALREADY_EDITED_BY_PM));
        assertThat(transactions.commits).isZero();
        assertThat(transactions.rollbacks).isEqualTo(1);
    }

    @Test
    void unprotectedResultIsAppliedAndCompleted() throws Exception {
        analyses.complete(analysisId, output());
        assertThat(transactions.commits).isEqualTo(1);
        assertThat(mapper.readTree(analysis.getResult()).path("estimate_application").path("status").asText()).isEqualTo("APPLIED");
        verify(lines).deleteByRequestItemIdInAndEstimateStatus(List.of(itemId), "DRAFT");
    }

    @Test
    void unexpectedBusinessFailureStillRollsBackAndDoesNotCompleteAnalysis() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(access).assertProjectAccess(actorId, projectId);
        assertThatThrownBy(() -> analyses.complete(analysisId, output())).isInstanceOf(BusinessException.class);
        assertThat(transactions.rollbacks).isEqualTo(1);
        assertThat(analysis.getAnalysisStatus()).isEqualTo("QUEUED");
        assertThat(analysis.getResult()).isNull();
    }

    @Test
    void duplicateCallbackKeepsOriginalCandidateAndApplicationStatus() {
        protect(true);
        analyses.complete(analysisId, output());
        String stored = analysis.getResult();
        clearInvocations(lines);
        analyses.complete(analysisId, mapper.createObjectNode().put("status", "changed"));
        assertThat(analysis.getResult()).isEqualTo(stored);
        verifyNoInteractions(lines);
    }

    @SuppressWarnings("unchecked")
    private <T> T proxy(T target) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource()));
        return (T) factory.getProxy();
    }

    private static class Transaction implements SmartTransactionObject {
        boolean active;
        boolean rollbackOnly;
        @Override public boolean isRollbackOnly() { return rollbackOnly; }
        @Override public void flush() {}
    }

    private static class MemoryTransactionManager extends AbstractPlatformTransactionManager {
        Transaction current;
        int commits;
        int rollbacks;
        @Override protected Object doGetTransaction() { return current == null ? new Transaction() : current; }
        @Override protected boolean isExistingTransaction(Object transaction) { return ((Transaction) transaction).active; }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) {
            current = (Transaction) transaction;
            current.active = true;
        }
        @Override protected void doCommit(DefaultTransactionStatus status) { commits++; }
        @Override protected void doRollback(DefaultTransactionStatus status) { rollbacks++; }
        @Override protected void doSetRollbackOnly(DefaultTransactionStatus status) { ((Transaction) status.getTransaction()).rollbackOnly = true; }
        @Override protected void doCleanupAfterCompletion(Object transaction) { current = null; }
    }
}
