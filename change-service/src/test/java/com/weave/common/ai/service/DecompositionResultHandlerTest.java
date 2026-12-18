package com.weave.common.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.dto.DecompositionCompletedEvent;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.DraftReviewContext;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

class DecompositionResultHandlerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ChangeRequestFacade changeRequestFacade;
    private ExternalMailIntakeFacade mailIntakeFacade;
    private ApplicationEventPublisher eventPublisher;
    private DecompositionResultHandler handler;


    private final UUID projectId = UUID.randomUUID();
    private final UUID changeRequestId = UUID.randomUUID();
    private final UUID reviewVersionId = UUID.randomUUID();
    private final UUID requestSourceId = UUID.randomUUID();
    private final com.weave.changerequest.dto.SourceAnalysisReference sourceRef =
            new com.weave.changerequest.dto.SourceAnalysisReference(requestSourceId, "a".repeat(64));
    private final UUID requestedBy = UUID.randomUUID();
    private final UUID aiAnalysisId = UUID.randomUUID();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        changeRequestFacade = mock(ChangeRequestFacade.class);
        mailIntakeFacade = mock(ExternalMailIntakeFacade.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        AiAnalysisFacade aiAnalysisFacade = mock(AiAnalysisFacade.class);
        ObjectProvider<AiAnalysisFacade> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(aiAnalysisFacade);
        handler = new DecompositionResultHandler(changeRequestFacade, provider, objectMapper, mailIntakeFacade, eventPublisher);

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        when(changeRequestFacade.getReviewContext(reviewVersionId)).thenReturn(
                new ReviewContext(reviewVersionId, projectId, UUID.randomUUID(), null, changeRequestId, 1, false));
        when(changeRequestFacade.requireDraftReview(reviewVersionId)).thenReturn(new DraftReviewContext(reviewVersionId, 3L));
        when(changeRequestFacade.getAnalysisSource(changeRequestId, sourceRef)).thenReturn(new ChangeRequestSourceContext(
                changeRequestId, projectId, "검색 기능 개선", requestSourceId, "상품 리뷰 기능을 추가해주세요.", now));
        when(aiAnalysisFacade.getAnalysis(aiAnalysisId)).thenReturn(new AiAnalysisView(aiAnalysisId, reviewVersionId,
                "DECOMPOSITION", "QUEUED", objectMapper.createObjectNode().set("source_ref", objectMapper.valueToTree(sourceRef)),
                null, null, false, requestedBy, now, null));
        when(changeRequestFacade.getReviewItems(reviewVersionId)).thenReturn(new ReviewItemsResponse(
                reviewVersionId, changeRequestId, projectId, null, List.of(), List.of(
                        new ReviewItemsResponse.Item(UUID.randomUUID(), UUID.randomUUID(), "상품 리뷰 기능 추가",
                                "function", requestSourceId, 0, 10, "AI"),
                        new ReviewItemsResponse.Item(UUID.randomUUID(), UUID.randomUUID(), "리뷰 사진도 필요한가요?",
                                "question", requestSourceId, null, null, "AI"))));
    }

    private JsonNode output(String status) throws Exception {
        return objectMapper.readTree("""
                {"status":"%s","new_field_from_agent":"무시돼야 함","summary":"상품 리뷰 기능 추가 요청.","title":"상품 리뷰 기능 추가","items":[
                  {"item_id":"i1","item_type":"function","intent":"change_request","text":" 상품 리뷰 기능 추가 ",
                   "spans":[{"start":0,"end":10,"text":"상품 리뷰 기능"}],"change_kind":"feature_add","extra":1},
                  {"item_id":"i2","item_type":"question","text":"리뷰 사진도 필요한가요?","spans":[{"start":0,"end":999}]},
                  {"item_id":"i3","item_type":"function","text":"   "}
                ],"questions":[]}
                """.formatted(status));
    }

    @Test
    @DisplayName("AI 항목을 요청자 이름으로 현재 검토 버전에 저장한다 (모르는 필드는 무시)")
    void savesItems() throws Exception {
        handler.onCompleted(aiAnalysisId, reviewVersionId, output("READY"));

        ArgumentCaptor<SaveRequestItemsRequest> captor = ArgumentCaptor.forClass(SaveRequestItemsRequest.class);
        verify(changeRequestFacade).saveRequestItems(eq(projectId), eq(changeRequestId), eq(reviewVersionId), eq(requestedBy),
                captor.capture());
        SaveRequestItemsRequest saved = captor.getValue();
        assertThat(saved.expectedItemRevision()).isEqualTo(3L);
        assertThat(saved.items()).hasSize(2);                       // 빈 항목은 저장하지 않는다

        SaveRequestItemsRequest.Item function = saved.items().get(0);
        assertThat(function.content()).isEqualTo("상품 리뷰 기능 추가");
        assertThat(function.itemType()).isEqualTo("function");
        assertThat(function.changeKind()).isEqualTo("feature_add");
        assertThat(function.requestSourceId()).isEqualTo(requestSourceId);
        assertThat(function.sourceStart()).isEqualTo(0);
        assertThat(function.sourceEnd()).isEqualTo(10);

        SaveRequestItemsRequest.Item question = saved.items().get(1);
        assertThat(question.changeKind()).isNull();                // function이 아니면 하위 분류 없음
        assertThat(question.sourceStart()).isNull();               // 원문 범위를 벗어난 위치는 버린다
    }

    @Test
    @DisplayName("AI가 ERROR 상태로 보내면 저장하지 않고 거부한다")
    void rejectsErrorStatus() throws Exception {
        assertThatThrownBy(() -> handler.onCompleted(aiAnalysisId, reviewVersionId, output("ERROR")))
                .isInstanceOf(BusinessException.class);
        verify(changeRequestFacade, never()).saveRequestItems(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("결과 형식이 틀리면 거부한다")
    void rejectsMalformedOutput() throws Exception {
        assertThatThrownBy(() -> handler.onCompleted(aiAnalysisId, reviewVersionId, objectMapper.readTree("{\"items\":\"x\"}")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("저장 후 function 항목 수를 담아 분해 완료 이벤트를 발행한다")
    void publishesCompletedEvent() throws Exception {
        handler.onCompleted(aiAnalysisId, reviewVersionId, output("READY"));

        verify(eventPublisher).publishEvent(new DecompositionCompletedEvent(
                projectId, changeRequestId, reviewVersionId, requestedBy, 1, 0));
    }

    @Test
    @DisplayName("자동 수집 회신이면 전체 교체 대신 최신 원문 항목만 덧붙인다")
    void appendsItemsForExternalReply() throws Exception {
        when(mailIntakeFacade.isExternalReply(changeRequestId)).thenReturn(true);

        handler.onCompleted(aiAnalysisId, reviewVersionId, output("READY"));

        verify(mailIntakeFacade).appendRequestItems(eq(projectId), eq(changeRequestId), eq(reviewVersionId),
                eq(requestedBy), eq(3L), eq(requestSourceId), any(), org.mockito.ArgumentMatchers.argThat(l -> l.size() == 2));
        verify(changeRequestFacade, never()).saveRequestItems(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("회신 결과에 action이 있으면 추가·수정·철회로 반영한다 (대상 ID가 UUID가 아니면 추가)")
    void appliesThreadActionsForReply() throws Exception {
        when(mailIntakeFacade.isExternalReply(changeRequestId)).thenReturn(true);
        UUID target = UUID.randomUUID();
        JsonNode out = objectMapper.readTree("""
                {"status":"READY","items":[
                  {"item_type":"function","text":"영문 페이지를 언어 선택으로 전환","spans":[],"action":"update","target_item_id":"%s"},
                  {"item_type":"function","text":"검색 필터 철회","spans":[],"action":"retract","target_item_id":"%s"},
                  {"item_type":"function","text":"카카오 로그인 추가","spans":[],"action":"new"},
                  {"item_type":"function","text":"이상한 대상","spans":[],"action":"update","target_item_id":"CR-1"}
                ],"questions":[]}
                """.formatted(target, target));

        handler.onCompleted(aiAnalysisId, reviewVersionId, out);

        ArgumentCaptor<List<com.weave.changerequest.dto.ThreadItemChange>> captor = ArgumentCaptor.forClass(List.class);
        verify(mailIntakeFacade).applyThreadItems(eq(projectId), eq(changeRequestId), eq(reviewVersionId),
                eq(requestedBy), eq(3L), eq(requestSourceId), any(), captor.capture());
        var actions = captor.getValue().stream().map(c -> c.action() + ":" + (c.targetItemId() != null)).toList();
        assertThat(actions).containsExactly("UPDATE:true", "RETRACT:true", "NEW:false", "NEW:false");
        verify(mailIntakeFacade, never()).appendRequestItems(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("Agent 1 요약·제목을 시작 시 고정한 원문에 저장한다")
    void savesSummaryAndTitleOnLatestSource() throws Exception {
        handler.onCompleted(aiAnalysisId, reviewVersionId, output("READY"));

        verify(changeRequestFacade).updateSourceAnalysis(changeRequestId, sourceRef, "상품 리뷰 기능 추가 요청.", "상품 리뷰 기능 추가");
    }
    @Test
    @DisplayName("새 회신이 와도 완료 시 최신 원문을 다시 선택하지 않는다")
    void doesNotResolveLatestSourceAfterAnalysis() throws Exception {
        handler.onCompleted(aiAnalysisId, reviewVersionId, output("READY"));
        verify(changeRequestFacade, never()).getLatestSourceContext(any());
        verify(changeRequestFacade).getAnalysisSource(changeRequestId, sourceRef);
        verify(changeRequestFacade).updateSourceAnalysis(changeRequestId, sourceRef,
                "상품 리뷰 기능 추가 요청.", "상품 리뷰 기능 추가");
    }

}
