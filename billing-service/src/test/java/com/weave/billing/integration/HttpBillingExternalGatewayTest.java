package com.weave.billing.integration;
import java.net.InetAddress;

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
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HttpBillingExternalGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;
    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
        servers.forEach(value -> value.stop(0));
    }

    @Test
    @DisplayName("합의 항목을 변환하고 요청 정보를 검증한다")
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

    @Test
    @DisplayName("합의의 프로젝트 ID를 변환한다")
    void mapsProjectId() throws IOException { UUID agreement = UUID.randomUUID(), project = UUID.randomUUID(); AtomicReference<String> path = new AtomicReference<>();
        start(exchange -> { path.set(exchange.getRequestURI().getPath()); respond(exchange, 200, "{\"projectId\":\"" + project + "\"}"); });
        assertEquals(project, gateway().getAgreementProjectId(agreement)); assertEquals("/internal/v1/agreements/" + agreement + "/project", path.get()); }

    @Test
    @DisplayName("404 업무 오류는 원격 오류를 그대로 전달하고 토큰을 노출하지 않는다")
    void mapsNotFoundToRemoteError() throws IOException { start(exchange -> respond(exchange, 404, "{\"code\":\"GLOBAL_NOT_FOUND\",\"message\":\"없습니다\",\"retryable\":false}")); BusinessException e = assertThrows(BusinessException.class, () -> gateway().getAgreementItem(UUID.randomUUID())); assertEquals("GLOBAL_NOT_FOUND", e.getErrorCode().getCode()); assertEquals("없습니다", e.getMessage()); assertFalse(e.getMessage().contains(token)); }
    @Test
    @DisplayName("400 업무 오류는 원격 오류를 그대로 전달한다")
    void mapsBadRequestToRemoteError() throws IOException {
        start(exchange -> respond(exchange, 400, "{\"code\":\"BILLING_X\",\"message\":\"잘못됨\",\"retryable\":false}"));
        BusinessException exception = assertThrows(BusinessException.class, () -> gateway().getAgreementItem(UUID.randomUUID()));
        assertEquals(400, exception.getErrorCode().getStatus().value());
        assertEquals("BILLING_X", exception.getErrorCode().getCode());
        assertEquals("잘못됨", exception.getMessage());
    }
    @Test
    @DisplayName("401 응답은 외부 미연결이다")
    void mapsUnauthorizedToNotConnected() throws IOException { assertStatus(401); }
    @Test
    @DisplayName("500 응답은 외부 미연결이고 토큰을 노출하지 않는다")
    void mapsServerErrorToNotConnected() throws IOException { assertStatus(500); }
    @Test
    @DisplayName("빈 본문은 외부 미연결이다")
    void mapsEmptyBodyToNotConnected() throws IOException { start(exchange -> respond(exchange, 200, "")); assertNotConnected(gateway()); }
    @Test
    @DisplayName("시간 초과는 외부 미연결이고 토큰을 노출하지 않는다")
    void mapsTimeoutToNotConnected() throws IOException { start(exchange -> { try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }); BusinessException e = assertThrows(BusinessException.class, () -> new HttpBillingExternalGateway(baseUrl(), token, Duration.ofMillis(200)).getAgreementItem(UUID.randomUUID())); assertEquals(BillingErrorCode.EXTERNAL_NOT_CONNECTED, e.getErrorCode()); assertFalse(e.getMessage().contains(token)); }
    @Test
    @DisplayName("연결 거부는 외부 미연결이다")
    void mapsConnectionRefusedToNotConnected() { assertNotConnected(new HttpBillingExternalGateway("http://127.0.0.1:1", token, Duration.ofMillis(200))); }
    @Test
    @DisplayName("위임 메서드 9개는 HTTP 없이 외부 미연결이다")
    void delegatesUnsupportedOperations() { HttpBillingExternalGateway g = new HttpBillingExternalGateway("http://127.0.0.1:1", token, Duration.ofMillis(200)); UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        assertAll(() -> assertThrows(BusinessException.class, () -> g.assertProjectAccess(a,b)), () -> assertThrows(BusinessException.class, () -> g.assertCanApprove(a,b)), () -> assertThrows(BusinessException.class, () -> g.assertCanExecute(a,b)), () -> assertThrows(BusinessException.class, () -> g.assertCanManageInvoice(a,b)), () -> assertThrows(BusinessException.class, () -> g.assertCanIssueInvoice(a,b)), () -> assertThrows(BusinessException.class, () -> g.validateJobRole(a,b)), () -> assertThrows(BusinessException.class, () -> g.validateAcceptanceEvidenceFiles(a,List.of(b))), () -> assertThrows(BusinessException.class, () -> g.validateBillingEvidenceFiles(a,List.of(b))), () -> assertThrows(BusinessException.class, () -> g.recordAudit(a,"x",b,"x",a,"x",Map.of(),Map.of()))); }

    @Test @DisplayName("권한 검사는 identity 서비스에 권한과 식별자를 전달한다")
    void checksAllPermissions() throws IOException { UUID member = UUID.randomUUID(), project = UUID.randomUUID(); AtomicReference<String> body = new AtomicReference<>(); HttpServer identity = startServer(e -> { body.set(new String(e.getRequestBody().readAllBytes())); respond(e, 204, ""); }); HttpBillingExternalGateway g = gateway("http://127.0.0.1:1", baseUrl(identity), "http://127.0.0.1:1"); g.assertProjectAccess(member, project); assertPermission(body.get(), member, project, "ACCESS"); g.assertCanApprove(member, project); assertPermission(body.get(), member, project, "APPROVE"); g.assertCanExecute(member, project); assertPermission(body.get(), member, project, "MANAGE"); g.assertCanManageInvoice(member, project); assertPermission(body.get(), member, project, "MANAGE"); g.assertCanIssueInvoice(member, project); assertPermission(body.get(), member, project, "APPROVE"); }

    private void assertPermission(String body, UUID member, UUID project, String permission) { assertTrue(body.contains(member.toString()) && body.contains(project.toString()) && body.contains("\"permission\":\"" + permission + "\"")); }

    @Test @DisplayName("직무 역할 검증은 project 서비스의 POST 경로를 호출한다")
    void validatesJobRole() throws IOException { UUID p = UUID.randomUUID(), j = UUID.randomUUID(); AtomicReference<String> path = new AtomicReference<>(); HttpServer projectServer = startServer(e -> { path.set(e.getRequestURI().getPath()); respond(e, 204, ""); }); gateway("http://127.0.0.1:1", "http://127.0.0.1:1", baseUrl(projectServer)).validateJobRole(p, j); assertEquals("/internal/v1/projects/" + p + "/job-roles/" + j + "/validate", path.get()); }

    @Test @DisplayName("증빙 파일 검증은 project 서비스에 ID 목록을 전달한다")
    void validatesEvidenceFiles() throws IOException { UUID p = UUID.randomUUID(), id = UUID.randomUUID(); AtomicReference<String> path = new AtomicReference<>(), body = new AtomicReference<>(); HttpServer projectServer = startServer(e -> { path.set(e.getRequestURI().getPath()); body.set(new String(e.getRequestBody().readAllBytes())); respond(e, 204, ""); }); HttpBillingExternalGateway g = gateway("http://127.0.0.1:1", "http://127.0.0.1:1", baseUrl(projectServer)); g.validateAcceptanceEvidenceFiles(p, List.of(id)); assertTrue(path.get().contains("acceptance-evidence")); assertTrue(body.get().contains(id.toString())); g.validateBillingEvidenceFiles(p, List.of(id)); assertTrue(path.get().contains("billing-evidence")); }

    @Test @DisplayName("감사 기록은 membership 조회 후 identity 감사 API를 호출한다")
    void recordsAuditInOrder() throws IOException { UUID p = UUID.randomUUID(), company = UUID.randomUUID(), actor = UUID.randomUUID(); List<String> paths = new ArrayList<>(); AtomicReference<String> body = new AtomicReference<>(); HttpServer projectServer = startServer(e -> { paths.add(e.getRequestURI().getPath()); respond(e, 200, "{\"projectId\":\"" + p + "\",\"companyId\":\"" + company + "\"}"); }); HttpServer identity = startServer(e -> { paths.add(e.getRequestURI().getPath()); body.set(new String(e.getRequestBody().readAllBytes())); respond(e, 204, ""); }); gateway("http://127.0.0.1:1", baseUrl(identity), baseUrl(projectServer)).recordAudit(p, "INVOICE", UUID.randomUUID(), "ISSUE", actor, "reason", Map.of(), Map.of()); assertEquals(2, paths.size()); assertTrue(paths.get(0).endsWith("/membership")); assertTrue(paths.get(1).endsWith("/audits")); assertTrue(body.get().contains(company.toString()) && body.get().contains(actor.toString()) && body.get().contains("occurredAt")); }

    @Test @DisplayName("membership 204는 전역 미존재 오류로 변환된다")
    void mapsEmptyMembershipToNotFound() throws IOException { HttpServer projectServer = startServer(e -> respond(e, 204, "")); BusinessException e = assertThrows(BusinessException.class, () -> gateway("http://127.0.0.1:1", "http://127.0.0.1:1", baseUrl(projectServer)).recordAudit(UUID.randomUUID(), "X", UUID.randomUUID(), "Y", UUID.randomUUID(), "", Map.of(), Map.of())); assertEquals("GLOBAL_NOT_FOUND", e.getErrorCode().getCode()); }

    @Test @DisplayName("identity 403 업무 오류는 그대로 전달된다")
    void preservesIdentityForbidden() throws IOException { HttpServer identity = startServer(e -> respond(e, 403, "{\"code\":\"GLOBAL_FORBIDDEN\",\"message\":\"forbidden\",\"retryable\":false}")); BusinessException e = assertThrows(BusinessException.class, () -> gateway("http://127.0.0.1:1", baseUrl(identity), "http://127.0.0.1:1").assertProjectAccess(UUID.randomUUID(), UUID.randomUUID())); assertEquals(403, e.getErrorCode().getStatus().value()); assertEquals("GLOBAL_FORBIDDEN", e.getErrorCode().getCode()); }

    @Test @DisplayName("identity 주소가 비어도 change 주소로 합의 항목을 조회한다")
    void usesChangeWhenIdentityIsEmpty() throws IOException { HttpServer change = startServer(e -> respond(e, 200, "{\"agreementItemId\":\"" + UUID.randomUUID() + "\",\"changeAgreementId\":\"" + UUID.randomUUID() + "\",\"projectId\":\"" + UUID.randomUUID() + "\",\"agreedAmount\":\"1\",\"currency\":\"KRW\",\"chargeType\":\"PAID\",\"completionRequired\":false,\"acceptanceRequired\":false}")); HttpBillingExternalGateway g = gateway(baseUrl(change), "", "http://127.0.0.1:1"); assertThrows(BusinessException.class, () -> g.assertProjectAccess(UUID.randomUUID(), UUID.randomUUID())); assertNotNull(g.getAgreementItem(UUID.randomUUID())); }

    @Test @DisplayName("정산 조회 창구는 project·change 경로와 응답 필드를 매핑한다")
    void mapsSettlementQueries() throws IOException {
        UUID project = UUID.randomUUID(), agreement = UUID.randomUUID(), item = UUID.randomUUID(), request = UUID.randomUUID(), review = UUID.randomUUID();
        AtomicReference<String> path = new AtomicReference<>();
        HttpServer projectServer = startServer(e -> { path.set(e.getRequestURI().getPath()); respond(e, 200, e.getRequestURI().getPath().endsWith("financial-context") ? "{\"contractAmount\":\"100\",\"currency\":\"KRW\"}" : "{\"revision\":2,\"asOf\":\"2026-01-01\",\"contractRevenue\":\"100\",\"expectedDirectCost\":\"60\",\"includedAgreementIds\":[]}"); });
        HttpServer changeServer = startServer(e -> { path.set(e.getRequestURI().getPath()); String p = e.getRequestURI().getPath(); if (p.endsWith("finalized-amounts")) respond(e, 200, "[{\"agreementId\":\""+agreement+"\",\"amount\":\"10\",\"currency\":\"KRW\",\"finalizedAt\":\"2026-01-01T00:00:00Z\"}]"); else if (p.endsWith("finalized-budget-items")) respond(e, 200, "[{\"agreementId\":\""+agreement+"\",\"requestItemId\":\""+item+"\",\"amount\":\"10\",\"currency\":\"KRW\",\"decision\":\"PAID\"}]"); else respond(e, 200, "{\"requestItemId\":\""+item+"\",\"changeRequestId\":\""+request+"\",\"projectId\":\""+project+"\",\"reviewVersionId\":\""+review+"\"}"); });
        HttpBillingExternalGateway g = gateway(baseUrl(changeServer), "", baseUrl(projectServer));
        assertEquals("KRW", g.financialContext(project).currency()); assertEquals(2, g.financialBasis(project).orElseThrow().revision());
        assertEquals(agreement, g.listFinalizedAmounts(project).getFirst().agreementId()); assertEquals(item, g.finalizedBudgetItems(project).getFirst().requestItemId());
        assertEquals(review, g.getRequestItemContext(item).reviewVersionId()); assertTrue(path.get().contains("request-items"));
    }

    @Test @DisplayName("정산 창구는 재무 기준 204를 빈 Optional로 매핑한다")
    void mapsEmptyFinancialBasis() throws IOException { HttpServer projectServer = startServer(e -> respond(e, 204, "")); assertTrue(gateway("http://127.0.0.1:1", "", baseUrl(projectServer)).financialBasis(UUID.randomUUID()).isEmpty()); }

    @Test @DisplayName("견적 요약 창구는 actor 헤더를 전달한다")
    void sendsEstimateActorHeader() throws IOException { AtomicReference<String> actor = new AtomicReference<>(); UUID id = UUID.randomUUID(), member = UUID.randomUUID(); HttpServer change = startServer(e -> { actor.set(e.getRequestHeaders().getFirst("X-Actor-Member-Id")); respond(e, 200, "{\"currency\":\"KRW\",\"lines\":[]}"); }); assertEquals("KRW", gateway(baseUrl(change), "", "http://127.0.0.1:1").getEstimateSummary(id, member).currency()); assertEquals(member.toString(), actor.get()); }

    @Test @DisplayName("청구 권한 창구는 identity에 MANAGE 권한을 전달한다")
    void validatesInvoicePermission() throws IOException { AtomicReference<String> body = new AtomicReference<>(); HttpServer identity = startServer(e -> { body.set(new String(e.getRequestBody().readAllBytes())); respond(e, 204, ""); }); UUID member=UUID.randomUUID(), project=UUID.randomUUID(); gateway("http://127.0.0.1:1", baseUrl(identity), "http://127.0.0.1:1").validateInvoicePermission(member, project); assertTrue(body.get().contains(member.toString()) && body.get().contains(project.toString()) && body.get().contains("\"permission\":\"MANAGE\"")); }

    private void assertStatus(int status) throws IOException { start(exchange -> respond(exchange, status, "")); BusinessException e = assertThrows(BusinessException.class, () -> gateway().getAgreementItem(UUID.randomUUID())); assertEquals(BillingErrorCode.EXTERNAL_NOT_CONNECTED, e.getErrorCode()); if (status == 500) assertFalse(e.getMessage().contains(token)); }
    private void assertNotConnected(HttpBillingExternalGateway g) { BusinessException e = assertThrows(BusinessException.class, () -> g.getAgreementItem(UUID.randomUUID())); assertEquals(BillingErrorCode.EXTERNAL_NOT_CONNECTED, e.getErrorCode()); }
    private HttpBillingExternalGateway gateway() { return new HttpBillingExternalGateway(baseUrl(), token, Duration.ofSeconds(5)); }
    private String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    private HttpBillingExternalGateway gateway(String change, String identity, String project) { return new HttpBillingExternalGateway(change, token, Duration.ofSeconds(5), identity, Duration.ofSeconds(5), project, Duration.ofSeconds(5)); }
    private HttpServer startServer(com.sun.net.httpserver.HttpHandler h) throws IOException { HttpServer value = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); value.createContext("/", h); value.start(); servers.add(value); return value; }
    private String baseUrl(HttpServer value) { return "http://127.0.0.1:" + value.getAddress().getPort(); }
    private void start(com.sun.net.httpserver.HttpHandler h) throws IOException { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", h); server.start(); }
    private static void respond(HttpExchange e, int status, String body) throws IOException { byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8); e.getResponseHeaders().set("Content-Type", "application/json"); e.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); try (var out = e.getResponseBody()) { out.write(bytes); } }
}
