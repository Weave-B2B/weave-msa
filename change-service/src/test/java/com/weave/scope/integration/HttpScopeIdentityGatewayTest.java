package com.weave.scope.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HttpScopeIdentityGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;
    private final AtomicReference<String> body = new AtomicReference<>();

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test @DisplayName("프로젝트 접근 권한 본문에 ACCESS를 보낸다")
    void assertsProjectAccess() throws Exception { start(204, ""); gateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()); assertTrue(body.get().contains("\"permission\":\"ACCESS\"")); }

    @Test @DisplayName("감사 기록을 audits 경로와 ISO 시간으로 보낸다")
    void recordsAudit() throws Exception { start(204, ""); gateway().recordAudit(new ScopeIdentityGateway.AuditRecord(UUID.randomUUID(), UUID.randomUUID(), "SCOPE", UUID.randomUUID(), "UPDATED", UUID.randomUUID(), Map.of(), Map.of(), "r", OffsetDateTime.now())); assertTrue(body.get().contains("T")); }

    @Test @DisplayName("원격 403을 그대로 전달한다")
    void mapsForbidden() throws Exception { start(403, "{\"code\":\"GLOBAL_FORBIDDEN\",\"message\":\"m\",\"retryable\":false}"); BusinessException error = assertThrows(BusinessException.class, () -> gateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID())); assertEquals("GLOBAL_FORBIDDEN", error.getErrorCode().getCode()); }

    private HttpScopeIdentityGateway gateway() { return new HttpScopeIdentityGateway("http://127.0.0.1:" + server.getAddress().getPort(), token, Duration.ofSeconds(5)); }
    private void start(int status, String response) throws Exception { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", exchange -> { body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); byte[] bytes = response.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); try (var output = exchange.getResponseBody()) { output.write(bytes); } }); server.start(); }
}
