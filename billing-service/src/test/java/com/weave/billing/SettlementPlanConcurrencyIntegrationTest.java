package com.weave.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;

import com.weave.billing.dto.BillingDtos.InvoiceView;
import com.weave.billing.dto.SettlementDtos.Row;
import com.weave.billing.dto.SettlementDtos.Save;
import com.weave.billing.dto.SettlementDtos.View;
import com.weave.billing.entity.SettlementPlan;
import com.weave.billing.integration.BillingExternalGateway;
import com.weave.billing.repository.SettlementPlanRepository;
import com.weave.billing.service.BillingService;
import com.weave.billing.service.SettlementPlanService;
import com.weave.global.exception.BusinessException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ContextConfiguration(classes = com.weave.BillingServiceApplication.class)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class SettlementPlanConcurrencyIntegrationTest {
    @Autowired SettlementPlanService service;
    @Autowired SettlementPlanRepository repository;
    @MockitoBean BillingExternalGateway gateway;
    @MockitoBean BillingService billing;

    @Test
    @DisplayName("같은 정산 기준으로 동시에 저장하면 하나만 성공하고 나머지는 충돌한다")
    void onlyOneConcurrentSaveWithSameRevisionSucceeds() throws Exception {
        UUID project = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        when(gateway.financialContext(project)).thenReturn(new BillingExternalGateway.FinancialContext(new BigDecimal("100"), "KRW"));
        when(gateway.financialBasis(project)).thenReturn(java.util.Optional.empty());
        when(gateway.listFinalizedAmounts(project)).thenReturn(List.of());
        when(billing.listInvoices(project, actor)).thenReturn(List.<InvoiceView>of());
        doNothing().when(gateway).validateInvoicePermission(actor, project);

        String hash = service.get(project, actor).contextHash();
        Row row = new Row(UUID.randomUUID(), "1차", "정산", "계약", new BigDecimal("100"), null, null);
        Save request = new Save(0L, hash, List.of(row));

        int count = 8;
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = IntStream.range(0, count).mapToObj(i -> pool.submit((Callable<Object>) () -> {
                ready.countDown();
                start.await();
                try { return service.save(project, request, actor); }
                catch (BusinessException exception) { return exception; }
            })).toList();
            assertThat(ready.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Object> results = futures.stream().map(this::get).toList();
            assertThat(results.stream().filter(value -> value instanceof View).count()).isEqualTo(1);
            assertThat(results.stream().filter(value -> value instanceof BusinessException error
                    && "GLOBAL_CONFLICT".equals(error.getErrorCode().getCode())).count()).isEqualTo(count - 1);
            assertThat(repository.findById(project).orElseThrow().getRevision()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
            repository.deleteById(project);
        }
    }

    private Object get(Future<Object> future) {
        try { return future.get(); }
        catch (Exception exception) { throw new AssertionError(exception); }
    }
}
