package com.weave.common.ai.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.global.exception.BusinessException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class Agent1ClientTest {

    private Agent1Client client;
    private MockRestServiceServer mockServer;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        mockServer = MockRestServiceServer.bindTo(builder).build();
        client = new Agent1Client("http://localhost:8000", builder.baseUrl("http://localhost:8000").build());
    }

    @Test
    @DisplayName("Agent1 엔드포인트 호출 성공 시 구조화된 items와 questions를 반환한다")
    void itemize_success() {
        String responseJson = """
                {
                    "context": {"case_id": "CR-001", "project_id": "P-001", "title": "검색 필터 개선", "request_revision": 1},
                    "status": "READY_FOR_REVIEW",
                    "items": [
                        {
                            "item_id": "item-1",
                            "item_type": "function",
                            "intent": "change_request",
                            "text": "가격 범위 및 브랜드 필터 동시 적용 기능",
                            "spans": [{"start": 0, "end": 20, "text": "가격 범위 및 브랜드 필터"}],
                            "conditional_followup": null,
                            "inferred": false
                        }
                    ],
                    "questions": [
                        {
                            "question_id": "q-1",
                            "item_ids": ["item-1"],
                            "field": "scope",
                            "text": "필터 적용 시 재고 없는 상품 노출 여부 확인",
                            "blocking": false,
                            "status": "open"
                        }
                    ],
                    "meta": {
                        "result_id": "A1-CR-001-12345678",
                        "created_at": "2026-11-13T15:00:00Z",
                        "model": "gpt-4o-mini"
                    }
                }
                """;

        mockServer.expect(requestTo("http://localhost:8000/agent1/items"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        Agent1Request request = Agent1Request.of(
                "CR-001", "P-001", "검색 필터 개선", 1,
                "가격 범위 및 브랜드 필터를 동시에 적용할 수 있게 해주세요.", "2026-11-13T15:00:00Z", List.of()
        );

        Agent1Response response = client.itemize(request);

        mockServer.verify();
        assertThat(response).isNotNull();
        assertThat(response.status()).isEqualTo("READY_FOR_REVIEW");
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).itemId()).isEqualTo("item-1");
        assertThat(response.items().get(0).itemType()).isEqualTo("function");
        assertThat(response.items().get(0).text()).isEqualTo("가격 범위 및 브랜드 필터 동시 적용 기능");
        assertThat(response.items().get(0).spans()).hasSize(1);
        assertThat(response.questions()).hasSize(1);
        assertThat(response.questions().get(0).questionId()).isEqualTo("q-1");
        assertThat(response.meta().resultId()).isEqualTo("A1-CR-001-12345678");
    }

    @Test
    @DisplayName("AI 서버가 5xx 에러를 반환하면 BusinessException을 던진다")
    void itemize_serverError() {
        mockServer.expect(requestTo("http://localhost:8000/agent1/items"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        Agent1Request request = Agent1Request.of(
                "CR-001", "P-001", "테스트", 1, "내용", "2026-11-13T15:00:00Z", List.of()
        );

        assertThatThrownBy(() -> client.itemize(request))
                .isInstanceOf(BusinessException.class);

        mockServer.verify();
    }
}
