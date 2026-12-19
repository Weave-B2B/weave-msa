package com.weave.common.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.DraftReviewContext;
import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.client.Agent1Client;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.global.exception.BusinessException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class Agent1DecompositionServiceTest {

    private ChangeRequestFacade changeRequestFacade;
    private ExternalMailIntakeFacade mailIntakeFacade;
    private com.weave.mail.facade.MailReplyFacade mailReplyFacade;
    private Agent1Client agent1Client;
    private AiAnalysisFacade aiAnalysisFacade;
    private Agent1DecompositionService service;

    private final UUID projectId = UUID.randomUUID();
    private final UUID changeRequestId = UUID.randomUUID();
    private final UUID reviewVersionId = UUID.randomUUID();
    private final UUID actorMemberId = UUID.randomUUID();
    private final UUID aiJobId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        changeRequestFacade = mock(ChangeRequestFacade.class);
        mailIntakeFacade = mock(ExternalMailIntakeFacade.class);   // 회신 아님 → Optional.empty()
        mailReplyFacade = mock(com.weave.mail.facade.MailReplyFacade.class);
        agent1Client = mock(Agent1Client.class);
        aiAnalysisFacade = mock(AiAnalysisFacade.class);
        service = new Agent1DecompositionService(changeRequestFacade, agent1Client, mock(ChangeIdentityGateway.class),
                aiAnalysisFacade, new ObjectMapper(), mailIntakeFacade, mailReplyFacade);

        when(changeRequestFacade.getLatestSourceContext(changeRequestId)).thenReturn(new ChangeRequestSourceContext(
                changeRequestId, projectId, "검색 기능 개선", UUID.randomUUID(), "상품 리뷰 기능을 추가해주세요.",
                OffsetDateTime.now(ZoneOffset.UTC)));
        when(changeRequestFacade.requireDraftReview(reviewVersionId)).thenReturn(new DraftReviewContext(reviewVersionId, 0L));
        when(aiAnalysisFacade.requestDecomposition(any(), any(), any(), anyBoolean())).thenReturn(new AiJobView(aiJobId, "QUEUED"));
    }

    @Test
    @DisplayName("비동기 요청은 AI 서버로 보내도록(dispatch) 분석을 저장하고 바로 돌려준다")
    void requestDecomposition_dispatchesWithoutCallingAgent() {
        var ref = new com.weave.changerequest.dto.SourceAnalysisReference(UUID.randomUUID(), "a".repeat(64));
        when(changeRequestFacade.pinAnalysisSource(eq(changeRequestId), any(), any())).thenReturn(ref);
        AiJobView job = service.requestDecomposition(projectId, changeRequestId, reviewVersionId, actorMemberId);

        assertThat(job.aiAnalysisId()).isEqualTo(aiJobId);
        org.mockito.ArgumentCaptor<com.weave.common.ai.dto.DecompositionInput> captured =
                org.mockito.ArgumentCaptor.forClass(com.weave.common.ai.dto.DecompositionInput.class);
        verify(aiAnalysisFacade).requestDecomposition(eq(reviewVersionId), eq(actorMemberId), captured.capture(), eq(true));
        assertThat(captured.getValue().sourceRef()).isEqualTo(ref);
        assertThat(captured.getValue().payload().has("source_ref")).isFalse();
        verify(aiAnalysisFacade).requestDecomposition(eq(reviewVersionId), eq(actorMemberId), any(), eq(true));
        verify(agent1Client, never()).itemize(any());
    }

    @Test
    @DisplayName("진행 중인 항목 분해가 있으면 다시 요청할 수 없다")
    void requestDecomposition_conflictWhileInProgress() {
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), AiAnalysisFacade.DECOMPOSITION))
                .thenReturn(Map.of(reviewVersionId, new LatestAnalysisView(reviewVersionId, "QUEUED", null)));

        assertThatThrownBy(() -> service.requestDecomposition(projectId, changeRequestId, reviewVersionId, actorMemberId))
                .isInstanceOf(BusinessException.class);
        verify(aiAnalysisFacade, never()).requestDecomposition(any(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("동기 요청은 AI 서버로 보내지 않고 직접 호출한 뒤 결과를 complete로 넣는다 (항목 저장은 결과 처리기)")
    void decomposeAndSave_completesWithoutDispatch() {
        Agent1Response response = new Agent1Response(null, "READY", List.of(), List.of(), null, null, null);
        when(agent1Client.itemize(any(Agent1Request.class))).thenReturn(response);
        ReviewDetailResponse detail = mock(ReviewDetailResponse.class);
        when(changeRequestFacade.getReviewDetail(projectId, changeRequestId, reviewVersionId)).thenReturn(detail);

        assertThat(service.decomposeAndSave(projectId, changeRequestId, reviewVersionId, actorMemberId)).isSameAs(detail);
        verify(aiAnalysisFacade).requestDecomposition(eq(reviewVersionId), eq(actorMemberId), any(), eq(false));
        verify(aiAnalysisFacade).complete(eq(aiJobId), any());
        verify(changeRequestFacade, never()).saveRequestItems(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("동기 호출이 실패하면 분석을 실패(재시도 가능)로 남긴다")
    void decomposeAndSave_failsAnalysisOnAgentError() {
        when(agent1Client.itemize(any(Agent1Request.class))).thenThrow(new IllegalStateException("timeout"));

        assertThatThrownBy(() -> service.decomposeAndSave(projectId, changeRequestId, reviewVersionId, actorMemberId))
                .isInstanceOf(IllegalStateException.class);
        verify(aiAnalysisFacade).fail(aiJobId, Agent1DecompositionService.AGENT1_CALL_FAILED, true);
        verify(aiAnalysisFacade, never()).complete(any(), any());
    }

    @Test
    @DisplayName("다른 프로젝트의 변경 요청이면 분석을 만들지 않는다")
    void otherProject_forbidden() {
        assertThatThrownBy(() -> service.requestDecomposition(UUID.randomUUID(), changeRequestId, reviewVersionId, actorMemberId))
                .isInstanceOf(BusinessException.class);
        verify(aiAnalysisFacade, never()).requestDecomposition(any(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("자동 수집 회신이면 이전 메일과 현재 항목을 thread_context·existing_items로 붙이고, 아니면 보내지 않는다")
    void requestDecomposition_attachesThreadContextForReply() {
        java.util.UUID itemId = UUID.randomUUID();
        when(mailIntakeFacade.getThreadContext(changeRequestId, reviewVersionId)).thenReturn(java.util.Optional.of(
                new com.weave.changerequest.dto.ExternalThreadContext(
                        List.of(new com.weave.changerequest.dto.ExternalThreadContext.Message("m1",
                                OffsetDateTime.parse("2026-11-20T00:00:00Z"), "영문 상세페이지를 추가해 주세요.")),
                        List.of(new com.weave.changerequest.dto.ExternalThreadContext.Item(itemId, "function",
                                "영문 상품 상세페이지 추가")))));

        service.requestDecomposition(projectId, changeRequestId, reviewVersionId, actorMemberId);

        var captor = org.mockito.ArgumentCaptor.forClass(com.weave.common.ai.dto.DecompositionInput.class);
        verify(aiAnalysisFacade).requestDecomposition(eq(reviewVersionId), eq(actorMemberId), captor.capture(), eq(true));
        var payload = captor.getValue().payload();
        org.assertj.core.api.Assertions.assertThat(payload.path("thread_context").get(0).path("text").asText())
                .isEqualTo("영문 상세페이지를 추가해 주세요.");
        org.assertj.core.api.Assertions.assertThat(payload.path("existing_items").get(0).path("item_id").asText())
                .isEqualTo(itemId.toString());
    }

    @Test
    @DisplayName("회신이 아니면 thread_context·existing_items를 보내지 않는다 (맥락 미지원 AI 서버와 호환)")
    void requestDecomposition_omitsThreadFieldsForFirstMail() {
        service.requestDecomposition(projectId, changeRequestId, reviewVersionId, actorMemberId);

        var captor = org.mockito.ArgumentCaptor.forClass(com.weave.common.ai.dto.DecompositionInput.class);
        verify(aiAnalysisFacade).requestDecomposition(eq(reviewVersionId), eq(actorMemberId), captor.capture(), eq(true));
        org.assertj.core.api.Assertions.assertThat(captor.getValue().payload().has("thread_context")).isFalse();
        org.assertj.core.api.Assertions.assertThat(captor.getValue().payload().has("existing_items")).isFalse();
    }

    @Test
    @DisplayName("완료 후 회신으로 만든 새 요청이면 이전 고객 메일과 보낸 견적 회신을 맥락으로만 붙이고 기존 항목은 보내지 않는다")
    void requestDecomposition_attachesPreviousRequestContext() {
        UUID previousId = UUID.randomUUID();
        when(mailIntakeFacade.getPreviousRequestContext(changeRequestId)).thenReturn(java.util.Optional.of(
                new com.weave.changerequest.dto.PreviousRequestContext(previousId, List.of(
                        new com.weave.changerequest.dto.ExternalThreadContext.Message("m1",
                                OffsetDateTime.parse("2026-11-20T00:00:00Z"), "결제 기능을 추가해 주세요.")))));
        when(mailReplyFacade.latestSentReply(previousId)).thenReturn(java.util.Optional.of(
                new com.weave.mail.facade.MailReplyFacade.SentReply("s1", OffsetDateTime.parse("2026-11-21T00:00:00Z"),
                        "견적 금액은 100만원입니다.")));

        service.requestDecomposition(projectId, changeRequestId, reviewVersionId, actorMemberId);

        var captor = org.mockito.ArgumentCaptor.forClass(com.weave.common.ai.dto.DecompositionInput.class);
        verify(aiAnalysisFacade).requestDecomposition(eq(reviewVersionId), eq(actorMemberId), captor.capture(), eq(true));
        var payload = captor.getValue().payload();
        org.assertj.core.api.Assertions.assertThat(payload.path("thread_context")).hasSize(2);
        org.assertj.core.api.Assertions.assertThat(payload.path("thread_context").get(1).path("text").asText())
                .isEqualTo("견적 금액은 100만원입니다.");
        org.assertj.core.api.Assertions.assertThat(payload.path("existing_items").size()).isZero();
    }

    @Test
    @DisplayName("이전 요청 맥락을 만들다 실패하면 맥락 없이 새 메일만 분석한다")
    void requestDecomposition_previousContextFailureFallsBack() {
        when(mailIntakeFacade.getPreviousRequestContext(changeRequestId)).thenThrow(new IllegalStateException("x"));

        service.requestDecomposition(projectId, changeRequestId, reviewVersionId, actorMemberId);

        var captor = org.mockito.ArgumentCaptor.forClass(com.weave.common.ai.dto.DecompositionInput.class);
        verify(aiAnalysisFacade).requestDecomposition(eq(reviewVersionId), eq(actorMemberId), captor.capture(), eq(true));
        org.assertj.core.api.Assertions.assertThat(captor.getValue().payload().path("thread_context").size()).isZero();
    }
}
