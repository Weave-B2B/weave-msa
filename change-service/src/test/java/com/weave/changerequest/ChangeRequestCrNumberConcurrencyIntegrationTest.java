package com.weave.changerequest;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.changerequest.dto.CreateChangeRequestRequest;
import com.weave.changerequest.dto.CreateChangeRequestResponse;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.service.ChangeRequestAuditService;
import com.weave.changerequest.service.ChangeRequestService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;

@SpringBootTest
@ContextConfiguration(classes = com.weave.changeservice.ChangeServiceApplication.class)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ChangeRequestCrNumberConcurrencyIntegrationTest {
    @Autowired ChangeRequestService service;
    @Autowired ChangeRequestRepository repository;
    @MockitoBean ChangeRequestAuditService audit;
    @MockitoBean ChangeIdentityGateway identity;
    @MockitoBean ChangeProjectGateway project;

    @Test
    void assignsContinuousNumbersWhenRequestsAreCreatedConcurrently() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        doNothing().when(project).requireProject(projectId);
        doNothing().when(project).validateRequestAttachments(projectId, List.of());
        doNothing().when(identity).assertChangeRequestPermission(any(), any(), any());

        CreateChangeRequestRequest request = new CreateChangeRequestRequest(
                "동시 생성 테스트", null, "NORMAL", "동시 생성", "PM", "PM", "EMAIL",
                OffsetDateTime.now(ZoneOffset.UTC), List.of());
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch ready = new CountDownLatch(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Callable<CreateChangeRequestResponse>> tasks = IntStream.range(0, 8)
                    .mapToObj(i -> (Callable<CreateChangeRequestResponse>) () ->
                            createAfterStart(ready, start, projectId, actor, request)).toList();
            List<Future<CreateChangeRequestResponse>> futures = tasks.stream().map(pool::submit).toList();
            assertThat(ready.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<String> numbers = new ArrayList<>();
            for (Future<CreateChangeRequestResponse> future : futures) numbers.add(future.get().crNumber());
            assertThat(numbers).containsExactlyInAnyOrderElementsOf(
                    IntStream.rangeClosed(1, 8).mapToObj(i -> "CR-%02d".formatted(i)).toList());
            assertThat(repository.findCrNumbersByProjectId(projectId)).containsExactlyInAnyOrderElementsOf(numbers);
        } finally {
            pool.shutdownNow();
        }
    }

    private CreateChangeRequestResponse createAfterStart(CountDownLatch ready, CountDownLatch start,
                                                          UUID projectId, UUID actor,
                                                          CreateChangeRequestRequest request) throws Exception {
        ready.countDown();
        assertThat(start.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        return service.create(projectId, actor, "RECEIVED", request);
    }
}
