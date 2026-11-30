package com.weave.project.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HttpProjectBillingGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("최상위 Map 응답을 프로젝트별 통화별 요약으로 변환한다")
    void mapsTopLevelResponse() throws IOException {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        start(exchange -> respond(exchange, 200, "{\"" + first + "\":[{\"currency\":\"KRW\",\"amount\":\"10.50\",\"billableCount\":2},{\"currency\":\"USD\",\"amount\":\"3.00\",\"billableCount\":1}],\"" + second + "\":[{\"currency\":\"KRW\",\"amount\":\"4.00\",\"billableCount\":1}]}"));

        Map<UUID, List<ProjectBillingGateway.UnbilledSummary>> result = gateway(Duration.ofSeconds(5))
                .getProjectUnbilledSummaries(List.of(first, second));

        assertEquals("KRW", result.get(first).get(0).currency());
        assertEquals("10.50", result.get(first).get(0).amount().toString());
        assertEquals(2, result.get(first).get(0).billableCount());
        assertEquals("USD", result.get(first).get(1).currency());
        assertEquals("KRW", result.get(second).get(0).currency());
    }

    @Test
    @DisplayName("POST 요청 경로 본문 헤더를 계약대로 보낸다")
    void sendsContractRequest() throws IOException {
        UUID projectId = UUID.randomUUID();
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> receivedToken = new AtomicReference<>();
        start(exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            receivedToken.set(exchange.getRequestHeaders().getFirst("X-Internal-Token"));
            respond(exchange, 200, "{}");
        });

        gateway(Duration.ofSeconds(5)).getProjectUnbilledSummaries(List.of(projectId));

        assertEquals("POST", method.get());
        assertEquals("/internal/v1/billing/projects/unbilled-summaries", path.get());
        assertEquals("{\"projectIds\":[\"" + projectId + "\"]}", body.get());
        assertEquals(token, receivedToken.get());
    }

    @Test
    @DisplayName("빈 projectIds는 HTTP 요청 없이 빈 Map을 반환한다")
    void returnsEmptyWithoutRequest() {
        AtomicInteger requests = new AtomicInteger();
        ProjectBillingGateway gateway = new HttpProjectBillingGateway("http://127.0.0.1:1", token, Duration.ofMillis(200));
        assertEquals(Map.of(), gateway.getProjectUnbilledSummaries(List.of()));
        assertEquals(0, requests.get());
    }

    @Test
    @DisplayName("오류 응답과 연결 오류는 외부 미연결로 변환한다")
    void mapsFailures() throws IOException {
        for (int status : List.of(401, 500)) {
            start(exchange -> respond(exchange, status, ""));
            BusinessException exception = assertThrows(BusinessException.class,
                    () -> gateway(Duration.ofSeconds(5)).getProjectUnbilledSummaries(List.of(UUID.randomUUID())));
            assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", exception.getErrorCode().getCode());
            assertFalse(exception.getMessage().contains(token));
            server.stop(0);
            server = null;
        }
        BusinessException refused = assertThrows(BusinessException.class,
                () -> new HttpProjectBillingGateway("http://127.0.0.1:1", token, Duration.ofMillis(200))
                        .getProjectUnbilledSummaries(List.of(UUID.randomUUID())));
        assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", refused.getErrorCode().getCode());
    }

    @Test
    @DisplayName("원격 400 업무 오류는 그대로 전달한다")
    void mapsBadRequestToRemoteError() throws IOException {
        start(exchange -> respond(exchange, 400, "{\"code\":\"BILLING_X\",\"message\":\"잘못됨\",\"retryable\":false}"));
        BusinessException exception = assertThrows(BusinessException.class,
                () -> gateway(Duration.ofSeconds(5)).getProjectUnbilledSummaries(List.of(UUID.randomUUID())));
        assertEquals(400, exception.getErrorCode().getStatus().value());
        assertEquals("BILLING_X", exception.getErrorCode().getCode());
        assertEquals("잘못됨", exception.getMessage());
    }

    @Test
    @DisplayName("시간 초과와 빈 본문은 외부 미연결로 변환한다")
    void mapsTimeoutAndEmptyBody() throws IOException {
        start(exchange -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        assertThrows(BusinessException.class, () -> gateway(Duration.ofMillis(200))
                .getProjectUnbilledSummaries(List.of(UUID.randomUUID())));
        server.stop(0);
        start(exchange -> respond(exchange, 200, ""));
        assertThrows(BusinessException.class, () -> gateway(Duration.ofSeconds(5))
                .getProjectUnbilledSummaries(List.of(UUID.randomUUID())));
    }

    private ProjectBillingGateway gateway(Duration timeout) {
        return new HttpProjectBillingGateway("http://127.0.0.1:" + server.getAddress().getPort(), token, timeout);
    }

    private void start(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", handler);
        server.start();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
