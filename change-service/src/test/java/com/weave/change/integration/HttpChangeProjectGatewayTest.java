package com.weave.change.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class HttpChangeProjectGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test @DisplayName("프로젝트 존재 확인 요청을 보낸다")
    void requiresProject() throws Exception { assertNoContent("/internal/v1/projects/", () -> gateway(mock()).requireProject(UUID.randomUUID())); }

    @Test @DisplayName("요청 첨부 파일 검증 본문을 보낸다")
    void validatesRequestAttachments() throws Exception { UUID id = UUID.randomUUID(); assertNoContent("request-attachments/validate", () -> gateway(mock()).validateRequestAttachments(id, List.of(UUID.randomUUID()))); }

    @Test @DisplayName("파일 요약 Map을 변환한다")
    void getsFileSummaries() throws Exception { UUID file = UUID.randomUUID(); start(200, "{\"" + file + "\":{\"fileObjectId\":\"" + file + "\",\"fileName\":\"a.txt\",\"fileSize\":3,\"contentType\":\"text/plain\"}}"); assertEquals("a.txt", gateway(mock()).getFileSummaries(List.of(file)).get(file).fileName()); }

    @Test @DisplayName("멤버십 컨텍스트를 변환하고 204를 빈 값으로 처리한다")
    void findsMembershipContext() throws Exception { start(200, "{\"projectId\":\"" + UUID.randomUUID() + "\",\"companyId\":\"" + UUID.randomUUID() + "\"}"); assertTrue(gateway(mock()).findMembershipContext(UUID.randomUUID()).isPresent()); server.stop(0); server = null; start(204, ""); assertTrue(gateway(mock()).findMembershipContext(UUID.randomUUID()).isEmpty()); }

    @Test @DisplayName("활성 기준선 여부를 변환한다")
    void checksActiveBaseline() throws Exception { start(200, "{\"active\":true}"); assertTrue(gateway(mock()).hasActiveBaseline(UUID.randomUUID())); }

    @Test @DisplayName("현재 기준선 ID를 변환한다")
    void getsCurrentBaselineId() throws Exception { UUID baseline = UUID.randomUUID(); start(200, "{\"baselineId\":\"" + baseline + "\"}"); assertEquals(baseline, gateway(mock()).getCurrentBaselineId(UUID.randomUUID())); }

    @Test @DisplayName("기준선 계약 문서 참조 JSON을 문자열로 변환한다")
    void getsBaselineContractReferences() throws Exception { UUID project = UUID.randomUUID(); UUID baseline = UUID.randomUUID(); start(200, "{\"references\":\"계약서 (CTR-001 v1)\\n추가 계약서 (CTR-002 v2)\"}"); assertEquals("계약서 (CTR-001 v1)\n추가 계약서 (CTR-002 v2)", gateway(mock()).getBaselineContractReferences(project, baseline)); assertTrue(path().contains("/internal/v1/projects/" + project + "/baselines/" + baseline + "/contract-references")); }

    @Test @DisplayName("합의 근거 파일 검증 요청을 보낸다")
    void validatesAgreementEvidenceFiles() throws Exception { assertNoContent("agreement-evidence/validate", () -> gateway(mock()).validateAgreementEvidenceFiles(UUID.randomUUID(), List.of(UUID.randomUUID()))); }

    @Test @DisplayName("합의 참조 검증 요청을 보낸다")
    void validatesAgreementReferences() throws Exception { assertNoContent("agreement-references/validate", () -> gateway(mock()).validateAgreementReferences(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())); }

    @Test @DisplayName("기준선 생성 응답을 반환하고 이벤트를 한 번 발행한다")
    void createsBaselineAndPublishesEvent() throws Exception { UUID project = UUID.randomUUID(); UUID requestedBy = UUID.randomUUID(); UUID baseline = UUID.randomUUID(); UUID previous = UUID.randomUUID(); OffsetDateTime createdAt = OffsetDateTime.now().withNano(0); ApplicationEventPublisher publisher = mock(); start(200, "{\"baselineId\":\"" + baseline + "\",\"baselineVersionNo\":2,\"previousBaselineId\":\"" + previous + "\",\"documentVersionId\":\"" + UUID.randomUUID() + "\",\"createdAt\":\"" + createdAt.toInstant() + "\"}"); ChangeProjectGateway.AgreementBaselineCommand command = new ChangeProjectGateway.AgreementBaselineCommand(project, previous, UUID.randomUUID(), UUID.randomUUID(), LocalDate.now(), "reason", requestedBy); ChangeProjectGateway.BaselineCreationResult result = gateway(publisher).createBaselineFromAgreement(command); assertEquals(baseline, result.baselineId()); ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class); verify(publisher).publishEvent(captor.capture()); assertEquals(new ChangeProjectGateway.BaselineChangedEvent(project, previous, baseline, 2, requestedBy, createdAt.toInstant().atOffset(java.time.ZoneOffset.UTC)), captor.getValue()); }

    @Test @DisplayName("원격 500은 외부 미연결로 변환하고 이벤트를 발행하지 않는다")
    void mapsServerErrorWithoutEvent() throws Exception { ApplicationEventPublisher publisher = mock(); start(500, ""); ChangeProjectGateway.AgreementBaselineCommand command = new ChangeProjectGateway.AgreementBaselineCommand(UUID.randomUUID(), null, UUID.randomUUID(), UUID.randomUUID(), LocalDate.now(), "reason", UUID.randomUUID()); BusinessException error = assertThrows(BusinessException.class, () -> gateway(publisher).createBaselineFromAgreement(command)); assertEquals("CR_EXTERNAL_NOT_CONNECTED", error.getErrorCode().getCode()); verifyNoInteractions(publisher); }

    private HttpChangeProjectGateway gateway(ApplicationEventPublisher publisher) { return new HttpChangeProjectGateway("http://127.0.0.1:" + server.getAddress().getPort(), token, Duration.ofSeconds(5), publisher); }
    private void assertNoContent(String fragment, Throwing action) throws Exception { start(204, ""); action.run(); assertTrue(path().contains(fragment)); }
    private String path() { return requestPath.get(); }
    private final AtomicReference<String> requestPath = new AtomicReference<>();
    private void start(int status, String body) throws IOException { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", exchange -> { requestPath.set(exchange.getRequestURI().toString()); exchange.getRequestBody().readAllBytes(); byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); try (var output = exchange.getResponseBody()) { output.write(bytes); } }); server.start(); }
    private interface Throwing { void run(); }
}
