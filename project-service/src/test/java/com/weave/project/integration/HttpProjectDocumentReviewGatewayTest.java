package com.weave.project.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HttpProjectDocumentReviewGatewayTest {
    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();

    @AfterEach
    void stopServer() { if (server != null) server.stop(0); }

    @Test
    @DisplayName("문서 검토 작업과 판정 근거 응답을 매핑한다")
    void mapsDocumentReviewResponses() throws Exception {
        UUID analysisId = UUID.randomUUID();
        start(200, "[{\"changeRequestId\":\"00000000-0000-0000-0000-000000000001\",\"crNumber\":\"CR-1\",\"changeRequestTitle\":\"변경\",\"reviewVersionId\":\"00000000-0000-0000-0000-000000000002\",\"requestItemId\":\"00000000-0000-0000-0000-000000000003\",\"itemContent\":\"내용\",\"aiAnalysisId\":\"00000000-0000-0000-0000-000000000004\",\"label\":\"CHANGE\",\"documentVersionId\":\"00000000-0000-0000-0000-000000000005\",\"documentChunkId\":\"00000000-0000-0000-0000-000000000006\",\"heading\":\"제목\",\"pageNumber\":1,\"quote\":\"인용\"}]");
        var gateway = gateway();
        var refs = gateway.getAiJudgmentRefs(UUID.randomUUID(), java.util.List.of(UUID.randomUUID()));
        assertEquals("CR-1", refs.getFirst().crNumber());
        org.junit.jupiter.api.Assertions.assertTrue(requestBody.get().contains("documentChunkIds"));
        org.junit.jupiter.api.Assertions.assertFalse(requestBody.get().contains("documentVersionIds"));
        server.stop(0); server = null;
        start(200, "{\"aiAnalysisId\":\"" + analysisId + "\",\"status\":\"QUEUED\"}");
        assertEquals(analysisId, gateway().requestDocumentReview(UUID.randomUUID(), UUID.randomUUID(), new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()).aiAnalysisId());
    }

    @Test
    @DisplayName("원격 업무 오류와 연결 실패를 그대로 변환한다")
    void mapsRemoteFailures() throws Exception {
        start(409, "{\"code\":\"CHANGE_CONFLICT\",\"message\":\"충돌\",\"retryable\":false}");
        BusinessException error = assertThrows(BusinessException.class,
                () -> gateway().requestDocumentReview(UUID.randomUUID(), UUID.randomUUID(), new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()));
        assertEquals("CHANGE_CONFLICT", error.getErrorCode().getCode());
        server.stop(0); server = null;
        error = assertThrows(BusinessException.class, () -> new HttpProjectDocumentReviewGateway("http://127.0.0.1:1", "t", Duration.ofMillis(100))
                .getAiJudgmentRefs(UUID.randomUUID(), java.util.List.of()));
        assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", error.getErrorCode().getCode());
    }

    private HttpProjectDocumentReviewGateway gateway() { return new HttpProjectDocumentReviewGateway("http://127.0.0.1:" + server.getAddress().getPort(), "token", Duration.ofSeconds(2)); }
    private void start(int status, String body) throws IOException { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", exchange -> respond(exchange, status, body)); server.start(); }
    private void respond(HttpExchange exchange, int status, String body) throws IOException { requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length); try (var out = exchange.getResponseBody()) { out.write(bytes); } }
}
