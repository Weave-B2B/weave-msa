package com.weave.common.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HttpProjectMembershipGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;
    @AfterEach void stopServer() { if (server != null) server.stop(0); }
    @Test @DisplayName("프로젝트 멤버십 응답에서 companyId를 반환한다") void findsCompanyId() throws IOException { UUID project = UUID.randomUUID(); UUID company = UUID.randomUUID(); AtomicReference<String> receivedToken = new AtomicReference<>(); start(e -> { receivedToken.set(e.getRequestHeaders().getFirst("X-Internal-Token")); respond(e, 200, "{\"projectId\":\"" + project + "\",\"companyId\":\"" + company + "\"}"); }); assertEquals(Optional.of(company), gateway().findCompanyId(project)); assertEquals(token, receivedToken.get()); }
    @Test @DisplayName("204 응답을 빈 Optional로 반환한다") void returnsEmpty() throws IOException { start(e -> respond(e, 204, "")); assertTrue(gateway().findCompanyId(UUID.randomUUID()).isEmpty()); }
    @Test @DisplayName("500 응답을 identity 연결 오류로 변환한다") void mapsServerError() throws IOException { start(e -> respond(e, 500, "")); BusinessException exception = assertThrows(BusinessException.class, () -> gateway().findCompanyId(UUID.randomUUID())); assertEquals("COMMON_EXTERNAL_NOT_CONNECTED", exception.getErrorCode().getCode()); }
    private HttpProjectMembershipGateway gateway() { return new HttpProjectMembershipGateway("http://127.0.0.1:" + server.getAddress().getPort(), token, Duration.ofSeconds(5)); }
    private void start(com.sun.net.httpserver.HttpHandler handler) throws IOException { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", handler); server.start(); }
    private static void respond(HttpExchange exchange, int status, String body) throws IOException { exchange.getRequestBody().readAllBytes(); byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); try (var output = exchange.getResponseBody()) { output.write(bytes); } }
}
