package com.weave.common.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.entity.ReviewVersion;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.changerequest.service.RequestItemService;
import com.weave.common.ai.client.Agent1Client;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.facade.CommonFacade;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class Agent1DecompositionServiceTest {

    private ChangeRequestRepository changeRequestRepository;
    private RequestSourceRepository requestSourceRepository;
    private ReviewVersionRepository reviewVersionRepository;
    private RequestItemService requestItemService;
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
        changeRequestRepository = mock(ChangeRequestRepository.class);
        requestSourceRepository = mock(RequestSourceRepository.class);
        reviewVersionRepository = mock(ReviewVersionRepository.class);
        requestItemService = mock(RequestItemService.class);
        agent1Client = mock(Agent1Client.class);
        commonFacade = mock(CommonFacade.class);
        aiAnalysisFacade = mock(AiAnalysisFacade.class);
        objectMapper = new ObjectMapper();

        service = new Agent1DecompositionService(
                changeRequestRepository,
                requestSourceRepository,
                reviewVersionRepository,
                requestItemService,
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
        ChangeRequest cr = ChangeRequest.create(
                projectId, null, "CR-1", "검색 기능 개선", "NORMAL", "RECEIVED", now, actorMemberId
        );
        ReviewVersion review = ReviewVersion.createDraft(cr, UUID.randomUUID(), 1, now, actorMemberId);
        RequestSource source = RequestSource.create(
                cr, "상품 리뷰 기능을 추가해주세요.", "고객", "PM", "EMAIL", now, "hash", now, actorMemberId
        );

        when(changeRequestRepository.findById(changeRequestId)).thenReturn(Optional.of(cr));
        when(reviewVersionRepository.findById(reviewVersionId)).thenReturn(Optional.of(review));
        when(requestSourceRepository.findAllByChangeRequestId(changeRequestId)).thenReturn(List.of(source));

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
        when(requestItemService.save(eq(projectId), eq(changeRequestId), eq(reviewVersionId), eq(actorMemberId), any()))
                .thenReturn(expectedDetail);

        ReviewDetailResponse response = service.decomposeAndSave(projectId, changeRequestId, reviewVersionId, actorMemberId);

        assertThat(response).isNotNull();
        verify(agent1Client).itemize(any(Agent1Request.class));
        verify(aiAnalysisFacade).complete(eq(aiJobId), any());

        ArgumentCaptor<SaveRequestItemsRequest> saveCaptor = ArgumentCaptor.forClass(SaveRequestItemsRequest.class);
        verify(requestItemService).save(eq(projectId), eq(changeRequestId), eq(reviewVersionId), eq(actorMemberId), saveCaptor.capture());

        SaveRequestItemsRequest captured = saveCaptor.getValue();
        assertThat(captured.items()).hasSize(1);
        assertThat(captured.items().get(0).content()).isEqualTo("상품 리뷰 기능 추가");
        assertThat(captured.items().get(0).changeKind()).isEqualTo("feature_add");
        assertThat(captured.items().get(0).itemType()).isEqualTo("function");
        assertThat(captured.items().get(0).sourceStart()).isEqualTo(0);
        assertThat(captured.items().get(0).sourceEnd()).isEqualTo(10);
    }
}
