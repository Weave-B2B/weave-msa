package com.weave.common.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.DraftReviewContext;
import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.client.Agent1Client;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.facade.CommonFacade;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class Agent1DecompositionServiceTest {

    private ChangeRequestFacade changeRequestFacade;
    private Agent1Client agent1Client;
    private CommonFacade commonFacade;
    private AiAnalysisFacade aiAnalysisFacade;
    private ObjectMapper objectMapper;

    private Agent1DecompositionService service;

    private final UUID projectId = UUID.randomUUID();
    private final UUID changeRequestId = UUID.randomUUID();
    private final UUID reviewVersionId = UUID.randomUUID();
    private final UUID actorMemberId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        changeRequestFacade = mock(ChangeRequestFacade.class);
        agent1Client = mock(Agent1Client.class);
        commonFacade = mock(CommonFacade.class);
        aiAnalysisFacade = mock(AiAnalysisFacade.class);
        objectMapper = new ObjectMapper();

        service = new Agent1DecompositionService(
                changeRequestFacade,
                agent1Client,
                commonFacade,
                aiAnalysisFacade,
                objectMapper
        );
    }

    @Test
    @DisplayName("원문을 Agent 1에 전달하고 파싱된 items를 RequestItemService에 저장한다")
    void decomposeAndSave_success() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        when(changeRequestFacade.getLatestSourceContext(changeRequestId)).thenReturn(new ChangeRequestSourceContext(
                changeRequestId, projectId, "검색 기능 개선",
                UUID.randomUUID(), "상품 리뷰 기능을 추가해주세요.", now
        ));
        when(changeRequestFacade.requireDraftReview(reviewVersionId))
                .thenReturn(new DraftReviewContext(reviewVersionId, 0L));

        UUID aiJobId = UUID.randomUUID();
        when(aiAnalysisFacade.requestDecomposition(any(), any(), any()))
                .thenReturn(new AiJobView(aiJobId, "QUEUED"));

        Agent1Response.ItemDto item1 = new Agent1Response.ItemDto(
                "item-1", "function", "change_request", "상품 리뷰 기능 추가",
                List.of(new Agent1Response.SpanDto(0, 10, "상품 리뷰 기능")), null, false, "feature_add"
        );
        Agent1Response agentResponse = new Agent1Response(
                null, "READY_FOR_REVIEW", List.of(item1), List.of(),
                new Agent1Response.MetaDto("res-1", now.toString(), "gpt-4o-mini")
        );
        when(agent1Client.itemize(any(Agent1Request.class))).thenReturn(agentResponse);

        ReviewDetailResponse expectedDetail = new ReviewDetailResponse(
                reviewVersionId, changeRequestId, projectId, null, 1,
                "DRAFT", null, null, actorMemberId,
                List.of(), List.of(), 1L, List.of(), 0L, List.of()
        );
        when(changeRequestFacade.saveRequestItems(eq(projectId), eq(changeRequestId), eq(reviewVersionId), eq(actorMemberId), any()))
                .thenReturn(expectedDetail);

        ReviewDetailResponse response = service.decomposeAndSave(projectId, changeRequestId, reviewVersionId, actorMemberId);

        assertThat(response).isNotNull();
        verify(agent1Client).itemize(any(Agent1Request.class));
        verify(aiAnalysisFacade).complete(eq(aiJobId), any());

        ArgumentCaptor<SaveRequestItemsRequest> saveCaptor = ArgumentCaptor.forClass(SaveRequestItemsRequest.class);
        verify(changeRequestFacade).saveRequestItems(eq(projectId), eq(changeRequestId), eq(reviewVersionId), eq(actorMemberId), saveCaptor.capture());

        SaveRequestItemsRequest captured = saveCaptor.getValue();
        assertThat(captured.items()).hasSize(1);
        assertThat(captured.items().get(0).content()).isEqualTo("상품 리뷰 기능 추가");
        assertThat(captured.items().get(0).changeKind()).isEqualTo("feature_add");
        assertThat(captured.items().get(0).itemType()).isEqualTo("function");
        assertThat(captured.items().get(0).sourceStart()).isEqualTo(0);
        assertThat(captured.items().get(0).sourceEnd()).isEqualTo(10);
    }
}
