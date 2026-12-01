package com.weave.estimate.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;

class HttpEstimateProjectGatewayTest {
    private HttpServer server; private final AtomicReference<String> path = new AtomicReference<>(); private final AtomicReference<String> body = new AtomicReference<>();
    @AfterEach void stopServer() { if (server != null) server.stop(0); }
    @Test @DisplayName("요금 카드를 ID로 조회한다") void findsRateCardById() throws Exception { UUID rate=UUID.randomUUID(); start(200,"{\"rateCardVersionId\":\""+rate+"\",\"hoursPerMd\":\"8.5\",\"roleRates\":[]}"); assertEquals(rate,gateway().findRateCardById(UUID.randomUUID(),rate).orElseThrow().rateCardVersionId()); assertTrue(path.get().contains("rate-cards/"+rate)); }
    @Test @DisplayName("현재 요금 카드의 역할 단가와 금액을 변환한다") void findsCurrentRateCard() throws Exception { UUID role=UUID.randomUUID(); start(200,"{\"rateCardVersionId\":\""+UUID.randomUUID()+"\",\"hoursPerMd\":\"8\",\"roleRates\":[{\"roleRateId\":\""+role+"\",\"jobRoleId\":\""+UUID.randomUUID()+"\",\"jobRoleCode\":\"BE\",\"jobRoleName\":\"Backend\",\"internalRate\":\"100.25\",\"sellingRate\":\"150.50\"}]}"); var x=gateway().findCurrentRateCard(UUID.randomUUID()).orElseThrow(); assertEquals("BE",x.roleRates().getFirst().jobRoleCode()); assertEquals("100.25",x.roleRates().getFirst().internalRate().toString()); assertEquals("150.50",x.roleRates().getFirst().sellingRate().toString()); server.stop(0); server=null; start(204,""); assertTrue(gateway().findCurrentRateCard(UUID.randomUUID()).isEmpty()); }
    @Test @DisplayName("현재 요금 카드의 grade를 역직렬화한다") void readsGrade() throws Exception { start(200,"{\"rateCardVersionId\":\""+UUID.randomUUID()+"\",\"hoursPerMd\":8,\"roleRates\":[{\"roleRateId\":\""+UUID.randomUUID()+"\",\"jobRoleId\":\""+UUID.randomUUID()+"\",\"jobRoleCode\":\"BE\",\"internalRate\":1,\"sellingRate\":2,\"grade\":\"JUNIOR\"}]}"); assertEquals(com.weave.estimate.dto.RateGrade.JUNIOR, gateway().findCurrentRateCard(UUID.randomUUID()).orElseThrow().roleRates().getFirst().grade()); }
    @Test @DisplayName("역할 단가 ID로 요금 카드를 조회한다") void findsRateCardByRoleRateId() throws Exception { UUID id=UUID.randomUUID(); start(200,"{\"rateCardVersionId\":\""+UUID.randomUUID()+"\",\"hoursPerMd\":8,\"roleRates\":[]}"); assertTrue(gateway().findRateCardByRoleRateId(id).isPresent()); assertTrue(path.get().contains("by-role-rate/"+id)); }
    @Test @DisplayName("프로젝트 직무 목록을 변환한다") void getsJobRolesByProject() throws Exception { UUID id=UUID.randomUUID(); start(200,"[{\"jobRoleId\":\""+id+"\",\"jobRoleCode\":\"BE\",\"jobRoleName\":\"Backend\"}]"); assertEquals("BE",gateway().getJobRolesByProject(UUID.randomUUID()).getFirst().jobRoleCode()); }
    @Test @DisplayName("현재 영향 워크북 검증 본문을 보낸다") void assertsImpactWorkbookCurrent() throws Exception { UUID v=UUID.randomUUID(); start(204,""); gateway().assertImpactWorkbookCurrent(UUID.randomUUID(),v,"sha"); assertTrue(body.get().contains(v.toString())); assertTrue(body.get().contains("sha")); }
    @Test @DisplayName("원격 400 응답을 그대로 전달한다") void preservesBadRequest() throws Exception { start(400,""); assertThrows(BusinessException.class,()->gateway().findCurrentRateCard(UUID.randomUUID())); }
    @Test @DisplayName("원격 500을 견적 외부 미연결로 변환한다") void mapsServerError() throws Exception { start(500,""); var e=assertThrows(BusinessException.class,()->gateway().findCurrentRateCard(UUID.randomUUID())); assertEquals("ESTIMATE_EXTERNAL_NOT_CONNECTED",e.getErrorCode().getCode()); }
    private HttpEstimateProjectGateway gateway(){return new HttpEstimateProjectGateway("http://127.0.0.1:"+server.getAddress().getPort(),UUID.randomUUID().toString(),Duration.ofSeconds(5));}
    private void start(int status,String response)throws Exception{server=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),0);server.createContext("/",e->{path.set(e.getRequestURI().toString());body.set(new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));byte[] b=response.getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);try(var o=e.getResponseBody()){o.write(b);}});server.start();}
}
