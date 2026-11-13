package com.weave.agreement.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.agreement.client.AiProposalDraftClient.ProposalDraftAiRequest;
import com.weave.agreement.client.AiProposalDraftClient.ProposalDraftAiResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AiProposalDraftClientTest {

    private RestClient.Builder builder;
    private MockRestServiceServer server;
    private AiProposalDraftClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new AiProposalDraftClient("http://ai-server:8000", "test-secret-token", builder);
    }

    @Test
    @DisplayName("AI 서버의 /agent3/proposal-draft로 문안 생성을 요청하고 응답을 정상 파싱한다")
    void generateDraft_ok() throws Exception {
        ProposalDraftAiRequest req = new ProposalDraftAiRequest(
                "CR-001", "PROJ-001", "REV-001",
                List.of("결제 추가"), List.of("API 개발"), 3500000L, "KRW", "mock-llm-v1"
        );

        ProposalDraftAiResponse expectedResp = new ProposalDraftAiResponse(
                "[CR-001] 변경 요청 검토 및 협의 제안서",
                "안녕하세요. 결제 추가 작업에 대해 3,500,000 KRW 제안드립니다.",
                "mock-llm-v1"
        );

        server.expect(requestTo("http://ai-server:8000/agent3/proposal-draft"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Internal-Token", "test-secret-token"))
                .andExpect(jsonPath("$.case_id").value("CR-001"))
                .andExpect(jsonPath("$.total_price").value(3500000))
                .andRespond(withSuccess(mapper.writeValueAsString(expectedResp), MediaType.APPLICATION_JSON));

        ProposalDraftAiResponse actual = client.generateDraft(req);

        assertThat(actual.subject()).isEqualTo("[CR-001] 변경 요청 검토 및 협의 제안서");
        assertThat(actual.body()).contains("3,500,000 KRW");
        server.verify();
    }
}
