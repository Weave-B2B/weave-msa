package com.weave.scope.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HttpScopeProjectGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;
    private final AtomicReference<String> uri = new AtomicReference<>();

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test @DisplayName("청크 Map과 ChunkView 필드를 변환한다")
    void getsChunks() throws Exception { UUID chunk = UUID.randomUUID(); start(200, "{\"" + chunk + "\":{\"documentChunkId\":\"" + chunk + "\",\"chunkText\":\"text\",\"pageNumber\":2,\"paragraphRef\":\"p\",\"startOffset\":1,\"endOffset\":4,\"documentVersionId\":\"" + UUID.randomUUID() + "\",\"documentVersionNo\":3,\"documentId\":\"" + UUID.randomUUID() + "\",\"documentTitle\":\"title\",\"documentType\":\"PDF\",\"baselineIds\":[]}}"); assertEquals("text", gateway().getChunks(java.util.List.of(chunk)).get(chunk).chunkText()); }

    @Test @DisplayName("버전·문단·페이지로 청크를 찾는다")
    void findsChunkWithAllQueryParameters() throws Exception { UUID result = UUID.randomUUID(); start(200, "{\"documentChunkId\":\"" + result + "\"}"); assertEquals(result, gateway().findChunk(UUID.randomUUID(), "p 1", 2).orElseThrow()); assertTrue(uri.get().contains("paragraphRef=p"), uri::get); assertTrue(uri.get().contains("pageNumber=2"), uri::get); }

    @Test @DisplayName("문단만 있을 때 페이지 쿼리를 생략한다")
    void findsChunkWithParagraphOnly() throws Exception { start(204, ""); gateway().findChunk(UUID.randomUUID(), "p", null); assertTrue(uri.get().contains("paragraphRef=p")); assertFalse(uri.get().contains("pageNumber")); }

    @Test @DisplayName("문단과 페이지가 모두 없을 때 두 쿼리를 생략한다")
    void findsChunkWithoutOptionalQueryParameters() throws Exception { start(204, ""); gateway().findChunk(UUID.randomUUID(), null, null); assertFalse(uri.get().contains("paragraphRef")); assertFalse(uri.get().contains("pageNumber")); }

    @Test @DisplayName("기준선 요약과 날짜를 변환한다")
    void getsBaselineSummary() throws Exception { UUID baseline = UUID.randomUUID(); start(200, "{\"baselineId\":\"" + baseline + "\",\"baselineEffectiveDate\":\"2026-11-26\"}"); ScopeProjectGateway.BaselineSummary summary = gateway().getBaselineSummary(baseline); assertEquals(LocalDate.of(2026, 11, 26), summary.baselineEffectiveDate()); }

    @Test @DisplayName("멤버십 컨텍스트를 변환하고 204를 빈 값으로 처리한다")
    void findsMembershipContext() throws Exception { start(204, ""); assertTrue(gateway().findMembershipContext(UUID.randomUUID()).isEmpty()); }

    @Test @DisplayName("원격 500을 범위 외부 미연결로 변환한다")
    void mapsServerError() throws Exception { start(500, ""); BusinessException error = assertThrows(BusinessException.class, () -> gateway().getBaselineSummary(UUID.randomUUID())); assertEquals("SCOPE_EXTERNAL_NOT_CONNECTED", error.getErrorCode().getCode()); }

    private HttpScopeProjectGateway gateway() { return new HttpScopeProjectGateway("http://127.0.0.1:" + server.getAddress().getPort(), token, Duration.ofSeconds(5)); }
    private void start(int status, String response) throws Exception { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", exchange -> { uri.set(exchange.getRequestURI().toString()); exchange.getRequestBody().readAllBytes(); byte[] bytes = response.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); try (var output = exchange.getResponseBody()) { output.write(bytes); } }); server.start(); }
}
