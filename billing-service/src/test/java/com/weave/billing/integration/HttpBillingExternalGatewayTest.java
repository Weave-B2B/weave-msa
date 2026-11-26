package com.weave.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.weave.billing.exception.BillingErrorCode;
import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.global.exception.BusinessException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HttpBillingExternalGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test @DisplayName("합의 항목을 변환하고 요청 정보를 검증한다")
    void mapsAgreementItemAndSendsInternalToken() throws IOException {
        UUID item = UUID.randomUUID(), agreement = UUID.randomUUID(), project = UUID.randomUUID();
        AtomicReference<String> method = new AtomicReference<>(), path = new AtomicReference<>(), header = new AtomicReference<>();
        start(exchange -> { method.set(exchange.getRequestMethod()); path.set(exchange.getRequestURI().getPath()); header.set(exchange.getRequestHeaders().getFirst("X-Internal-Token"));
            respond(exchange, 200, "{\"agreementItemId\":\"" + item + "\",\"changeAgreementId\":\"" + agreement + "\",\"projectId\":\"" + project + "\",\"agreedAmount\":\"1500000.00\",\"currency\":\"KRW\",\"chargeType\":\"PAID\",\"completionRequired\":true,\"acceptanceRequired\":true}"); });
        AgreementItemSnapshot result = gateway().getAgreementItem(item);
        assertAll(() -> assertEquals("GET", method.get()), () -> assertEquals("/internal/v1/agreements/items/" + item, path.get()),
                () -> assertEquals(token, header.get()), () -> assertEquals(project, result.projectId()), () -> assertEquals("PAID", result.chargeType()),
                () -> assertEquals("1500000.00", result.agreedAmount().toString()), () -> assertTrue(result.customerApproved()), () -> assertTrue(result.internallyApproved()));
    }

    @Test @DisplayName("합의의 프로젝트 ID를 변환한다")
    void mapsProjectId() throws IOException { UUID agreement = UUID.randomUUID(), project = UUID.randomUUID(); AtomicReference<String> path = new AtomicReference<>();
        start(exchange -> { path.set(exchange.getRequestURI().getPath()); respond(exchange, 200, "{\"projectId\":\"" + project + "\"}"); });
        assertEquals(project, gateway().getAgreementProjectId(agreement)); assertEquals("/internal/v1/agreements/" + agreement + "/project", path.get()); }

    @Test @DisplayName("404 응답은 찾을 수 없음이고 토큰을 노출하지 않는다")
    void mapsNotFoundToGlobalNotFound() throws IOException { start(exchange -> respond(exchange, 404, "")); BusinessException e = assertThrows(BusinessException.class, () -> gateway().getAgreementItem(UUID.randomUUID())); assertEquals("GLOBAL_NOT_FOUND", e.getErrorCode().getCode()); assertFalse(e.getMessage().contains(token)); }
    @Test @DisplayName("401 응답은 외부 미연결이다")
    void mapsUnauthorizedToNotConnected() throws IOException { assertStatus(401); }
    @Test @DisplayName("500 응답은 외부 미연결이고 토큰을 노출하지 않는다")
    void mapsServerErrorToNotConnected() throws IOException { assertStatus(500); }
    @Test @DisplayName("빈 본문은 외부 미연결이다")
    void mapsEmptyBodyToNotConnected() throws IOException { start(exchange -> respond(exchange, 200, "")); assertNotConnected(gateway()); }
    @Test @DisplayName("시간 초과는 외부 미연결이고 토큰을 노출하지 않는다")
    void mapsTimeoutToNotConnected() throws IOException { start(exchange -> { try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }); BusinessException e = assertThrows(BusinessException.class, () -> new HttpBillingExternalGateway(baseUrl(), token, Duration.ofMillis(200)).getAgreementItem(UUID.randomUUID())); assertEquals(BillingErrorCode.EXTERNAL_NOT_CONNECTED, e.getErrorCode()); assertFalse(e.getMessage().contains(token)); }
    @Test @DisplayName("연결 거부는 외부 미연결이다")
    void mapsConnectionRefusedToNotConnected() { assertNotConnected(new HttpBillingExternalGateway("http://localhost:1", token, Duration.ofMillis(200))); }
    @Test @DisplayName("위임 메서드 9개는 HTTP 없이 외부 미연결이다")
    void delegatesUnsupportedOperations() { HttpBillingExternalGateway g = new HttpBillingExternalGateway("http://localhost:1", token, Duration.ofMillis(200)); UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        assertAll(() -> assertThrows(BusinessException.class, () -> g.assertProjectAccess(a,b)), () -> assertThrows(BusinessException.class, () -> g.assertCanApprove(a,b)), () -> assertThrows(BusinessException.class, () -> g.assertCanExecute(a,b)), () -> assertThrows(BusinessException.class, () -> g.assertCanManageInvoice(a,b)), () -> assertThrows(BusinessException.class, () -> g.assertCanIssueInvoice(a,b)), () -> assertThrows(BusinessException.class, () -> g.validateJobRole(a,b)), () -> assertThrows(BusinessException.class, () -> g.validateAcceptanceEvidenceFiles(a,List.of(b))), () -> assertThrows(BusinessException.class, () -> g.validateBillingEvidenceFiles(a,List.of(b))), () -> assertThrows(BusinessException.class, () -> g.recordAudit(a,"x",b,"x",a,"x",Map.of(),Map.of()))); }

    private void assertStatus(int status) throws IOException { start(exchange -> respond(exchange, status, "")); BusinessException e = assertThrows(BusinessException.class, () -> gateway().getAgreementItem(UUID.randomUUID())); assertEquals(BillingErrorCode.EXTERNAL_NOT_CONNECTED, e.getErrorCode()); if (status == 500) assertFalse(e.getMessage().contains(token)); }
    private void assertNotConnected(HttpBillingExternalGateway g) { BusinessException e = assertThrows(BusinessException.class, () -> g.getAgreementItem(UUID.randomUUID())); assertEquals(BillingErrorCode.EXTERNAL_NOT_CONNECTED, e.getErrorCode()); }
    private HttpBillingExternalGateway gateway() { return new HttpBillingExternalGateway(baseUrl(), token, Duration.ofSeconds(1)); }
    private String baseUrl() { return "http://localhost:" + server.getAddress().getPort(); }
    private void start(com.sun.net.httpserver.HttpHandler h) throws IOException { server = HttpServer.create(new InetSocketAddress(0), 0); server.createContext("/", h); server.start(); }
    private static void respond(HttpExchange e, int status, String body) throws IOException { byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8); e.getResponseHeaders().set("Content-Type", "application/json"); e.sendResponseHeaders(status, bytes.length); try (var out = e.getResponseBody()) { out.write(bytes); } }
}
