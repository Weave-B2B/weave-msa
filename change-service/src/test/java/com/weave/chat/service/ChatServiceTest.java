package com.weave.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.changerequest.dto.ChangeRequestDetailResponse;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.chat.dto.ChatDtos.ChatAiRequest;
import com.weave.chat.dto.ChatDtos.ChatAiResponse;
import com.weave.chat.dto.ChatDtos.ChatAnalysisContext;
import com.weave.chat.dto.ChatDtos.ChatCitationDto;
import com.weave.chat.dto.ChatDtos.ChatMessagesResponse;
import com.weave.chat.dto.ChatDtos.SendChatMessageRequest;
import com.weave.chat.dto.ChatDtos.SendChatMessageResponse;
import com.weave.chat.entity.ChatMessage;
import com.weave.chat.entity.ChatThread;
import com.weave.chat.exception.ChatErrorCode;
import com.weave.chat.integration.ChatAiClient;
import com.weave.chat.repository.ChatMessageRepository;
import com.weave.chat.repository.ChatThreadRepository;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.integration.facade.GithubIntegrationFacade;
import com.weave.integration.facade.JiraIntegrationFacade;
import com.weave.run.facade.OrchestrationFacade;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.facade.ScopeFacade;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChatServiceTest {

    @Mock ChangeIdentityGateway changeIdentityGateway;
    @Mock ChangeRequestFacade changeRequestFacade;
    @Mock ChatThreadRepository threadRepository;
    @Mock ChatMessageRepository messageRepository;
    @Mock ScopeFacade scopeFacade;
    @Mock AiAnalysisFacade aiAnalysisFacade;
    @Mock EstimateFacade estimateFacade;
    @Mock OrchestrationFacade orchestrationFacade;
    @Mock ChangeProjectGateway changeProjectGateway;
    @Mock ChatAiClient chatAiClient;
    @Mock JiraIntegrationFacade jiraIntegrationFacade;
    @Mock GithubIntegrationFacade githubIntegrationFacade;
    @Mock TransactionTemplate transactionTemplate;

    private ChatContextBuilder contextBuilder;
    private ChatService chatService;
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T09:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        contextBuilder = new ChatContextBuilder(
                changeRequestFacade,
                scopeFacade,
                aiAnalysisFacade,
                estimateFacade,
                orchestrationFacade,
                changeProjectGateway,
                changeIdentityGateway
        );
        chatService = new ChatService(
                changeIdentityGateway,
                changeRequestFacade,
                threadRepository,
                messageRepository,
                contextBuilder,
                chatAiClient,
                jiraIntegrationFacade,
                githubIntegrationFacade,
                transactionTemplate,
                new ObjectMapper().findAndRegisterModules(),
                clock
        );
        when(jiraIntegrationFacade.hasActiveJiraAccess(any(), any())).thenReturn(true);
        when(githubIntegrationFacade.hasActiveGithubAccess(any(), any())).thenReturn(true);
    }

    @Test
    void getMessages_returnsEmptyWhenNoThreadExists() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.empty());

        ChatMessagesResponse res = chatService.getMessages(projectId, crId, memberId);
        assertThat(res.threadId()).isNull();
        assertThat(res.messages()).isEmpty();
        verify(changeIdentityGateway).assertProjectAccess(memberId, projectId);
        verify(changeRequestFacade).getDetailForMember(projectId, crId, memberId);
    }

    @Test
    void getMessages_masksPastSensitiveCostMessageAfterPermissionDowngrade() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        OffsetDateTime t0 = OffsetDateTime.now(clock);

        ChatThread thread = ChatThread.create(projectId, crId, memberId, t0);
        ChatMessage userMsg = ChatMessage.userMessage(thread.getThreadId(), null, null, "내부 원가 알려줘", "c-1", t0);
        ChatMessage sensitiveAssistant = ChatMessage.assistantMessage(
                thread.getThreadId(), userMsg.getMessageId(), null, null,
                "내부 원가는 1,000,000원, 마진은 33%입니다.",
                List.of(), Map.of("includesInternalCost", true, "route", "ANALYSIS_QA"),
                "COMPLETED", t0.plusSeconds(1)
        );

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getThreadId()))
                .thenReturn(List.of(userMsg, sensitiveAssistant));
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(changeIdentityGateway).assertCanApprove(memberId, projectId);

        ChatMessagesResponse res = chatService.getMessages(projectId, crId, memberId);
        assertThat(res.messages()).hasSize(2);
        assertThat(res.messages().get(1).content()).contains("권한 변경으로 인해");
        assertThat(res.messages().get(1).content()).doesNotContain("1,000,000");
    }

    @Test
    void sendMessage_persistsTurnAndMasksInternalCostForNonApprover() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        mockValidContext(projectId, crId, reviewId, baselineId, memberId, false);
        mockTxTemplate();

        Map<UUID, ChatMessage> store = new LinkedHashMap<>();
        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.empty());
        when(threadRepository.save(any(ChatThread.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.findTop10ByThreadIdAndStatusOrderByCreatedAtDesc(any(), eq("COMPLETED")))
                .thenReturn(List.of());
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            store.put(m.getMessageId(), m);
            return m;
        });
        when(messageRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));

        when(chatAiClient.answer(any())).thenReturn(new ChatAiResponse(
                "기존 분석 결과상 범위 외로 판단되었습니다.",
                "ANALYSIS_QA",
                "왜 범위 외인가요?",
                List.of(new ChatCitationDto("ANALYSIS", null, null, null, null, null, null, null, null, null, null, true, "item-1", "항목 1", null, null, null, null, null)),
                List.of(),
                List.of("analysis"),
                true,
                false,
                false,
                "GROUNDED"
        ));

        SendChatMessageResponse res = chatService.sendMessage(
                projectId, crId, memberId, new SendChatMessageRequest("왜 범위 외야?", "client-1"));

        assertThat(res.userMessage().content()).isEqualTo("왜 범위 외야?");
        assertThat(res.assistantMessage().content()).contains("범위 외");
        assertThat(res.assistantMessage().replyToMessageId()).isEqualTo(res.userMessage().messageId());

        ArgumentCaptor<ChatAiRequest> captor = ArgumentCaptor.forClass(ChatAiRequest.class);
        verify(chatAiClient).answer(captor.capture());
        ChatAnalysisContext ctx = captor.getValue().analysisContext();
        assertThat(ctx.estimate().totalPrice()).isEqualByComparingTo("1500000");
        assertThat(ctx.estimate().totalCost()).isNull();
        assertThat(ctx.estimate().margin()).isNull();
    }

    @Test
    void sendMessage_returnsCompletedReplyViaReplyToMessageIdForDuplicateClientMessageId() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        mockValidContext(projectId, crId, reviewId, baselineId, memberId, true);
        mockTxTemplate();

        OffsetDateTime t0 = OffsetDateTime.now(clock);
        ChatThread thread = ChatThread.create(projectId, crId, memberId, t0);
        ChatMessage prevUser = ChatMessage.userMessage(thread.getThreadId(), reviewId, baselineId, "중복 질문", "dup-1", t0);
        ChatMessage prevAssistant = ChatMessage.assistantMessage(
                thread.getThreadId(), prevUser.getMessageId(), reviewId, baselineId,
                "기존 응답", List.of(), Map.of("route", "ANALYSIS_QA"), "COMPLETED", t0.plusSeconds(1));

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdAndClientMessageId(thread.getThreadId(), "dup-1"))
                .thenReturn(Optional.of(prevUser));
        when(messageRepository.findForUpdateByThreadIdAndReplyToMessageId(thread.getThreadId(), prevUser.getMessageId()))
                .thenReturn(Optional.of(prevAssistant));

        SendChatMessageResponse res = chatService.sendMessage(
                projectId, crId, memberId, new SendChatMessageRequest("중복 질문", "dup-1"));

        assertThat(res.assistantMessage().content()).isEqualTo("기존 응답");
        verifyNoInteractions(chatAiClient);
    }

    @Test
    void sendMessage_rejectsConcurrentRequestWhenReplyIsPending() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        mockValidContext(projectId, crId, reviewId, baselineId, memberId, true);
        mockTxTemplate();

        OffsetDateTime t0 = OffsetDateTime.now(clock);
        ChatThread thread = ChatThread.create(projectId, crId, memberId, t0);
        ChatMessage prevUser = ChatMessage.userMessage(thread.getThreadId(), reviewId, baselineId, "동시 질문", "conc-1", t0);
        ChatMessage pendingAssistant = ChatMessage.assistantMessage(
                thread.getThreadId(), prevUser.getMessageId(), reviewId, baselineId,
                "", List.of(), Map.of(), "PENDING", t0.plusSeconds(1));

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdAndClientMessageId(thread.getThreadId(), "conc-1"))
                .thenReturn(Optional.of(prevUser));
        when(messageRepository.findForUpdateByThreadIdAndReplyToMessageId(thread.getThreadId(), prevUser.getMessageId()))
                .thenReturn(Optional.of(pendingAssistant));

        assertThatThrownBy(() -> chatService.sendMessage(
                projectId, crId, memberId, new SendChatMessageRequest("동시 질문", "conc-1")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ChatErrorCode.IN_PROGRESS);

        verifyNoInteractions(chatAiClient);
    }

    @Test
    void sendMessage_marksFailedOnTimeoutAndAllowsRetry() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        mockValidContext(projectId, crId, reviewId, baselineId, memberId, true);
        mockTxTemplate();

        Map<UUID, ChatMessage> store = new LinkedHashMap<>();
        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.empty());
        when(threadRepository.save(any(ChatThread.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.findTop10ByThreadIdAndStatusOrderByCreatedAtDesc(any(), eq("COMPLETED")))
                .thenReturn(List.of());
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            store.put(m.getMessageId(), m);
            return m;
        });
        when(messageRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        when(chatAiClient.answer(any())).thenThrow(new BusinessException(ChatErrorCode.AI_TIMEOUT));

        assertThatThrownBy(() -> chatService.sendMessage(
                projectId, crId, memberId, new SendChatMessageRequest("시간 초과 테스트", "t-1")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ChatErrorCode.AI_TIMEOUT);

        ChatMessage failedAssistant = store.values().stream()
                .filter(m -> "ASSISTANT".equals(m.getRole()))
                .findFirst()
                .orElseThrow();
        assertThat(failedAssistant.getStatus()).isEqualTo("FAILED");
    }

    @Test
    void sendMessage_rejectsDifferentQuestionWithSameClientMessageId() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        mockValidContext(projectId, crId, reviewId, baselineId, memberId, true);
        mockTxTemplate();

        OffsetDateTime t0 = OffsetDateTime.now(clock);
        ChatThread thread = ChatThread.create(projectId, crId, memberId, t0);
        ChatMessage prevUser = ChatMessage.userMessage(thread.getThreadId(), reviewId, baselineId, "원래 질문", "same-cid", t0);

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdAndClientMessageId(thread.getThreadId(), "same-cid"))
                .thenReturn(Optional.of(prevUser));

        assertThatThrownBy(() -> chatService.sendMessage(
                projectId, crId, memberId, new SendChatMessageRequest("다른 질문", "same-cid")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ChatErrorCode.CLIENT_MESSAGE_CONFLICT);

        verifyNoInteractions(chatAiClient);
    }

    @Test
    void stalePendingMessage_isExposedAsFailedAndRecoveredOnRetry() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        mockValidContext(projectId, crId, reviewId, baselineId, memberId, true);
        mockTxTemplate();

        OffsetDateTime staleTime = OffsetDateTime.now(clock).minusSeconds(120);
        ChatThread thread = ChatThread.create(projectId, crId, memberId, staleTime);
        ChatMessage userMsg = ChatMessage.userMessage(thread.getThreadId(), reviewId, baselineId, "복구 질문", "stale-1", staleTime);
        ChatMessage stalePending = ChatMessage.assistantMessage(
                thread.getThreadId(), userMsg.getMessageId(), reviewId, baselineId,
                "", List.of(), Map.of("pendingStartedAt", staleTime.toString()), "PENDING", staleTime);

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getThreadId()))
                .thenReturn(List.of(userMsg, stalePending));

        ChatMessagesResponse listRes = chatService.getMessages(projectId, crId, memberId);
        assertThat(listRes.messages().get(1).status()).isEqualTo("FAILED");
        assertThat(listRes.messages().get(1).content()).contains("중단되었습니다");

        when(messageRepository.findByThreadIdAndClientMessageId(thread.getThreadId(), "stale-1"))
                .thenReturn(Optional.of(userMsg));
        when(messageRepository.findForUpdateByThreadIdAndReplyToMessageId(thread.getThreadId(), userMsg.getMessageId()))
                .thenReturn(Optional.of(stalePending));
        when(messageRepository.findTop10ByThreadIdAndStatusOrderByCreatedAtDesc(thread.getThreadId(), "COMPLETED"))
                .thenReturn(List.of());
        when(messageRepository.findById(stalePending.getMessageId())).thenReturn(Optional.of(stalePending));
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> inv.getArgument(0));
        when(chatAiClient.answer(any())).thenReturn(new ChatAiResponse(
                "복구된 정상 답변입니다.", "ANALYSIS_QA", "복구 질문", List.of(), List.of(), List.of("analysis"), true, false, false, "GROUNDED"));

        SendChatMessageResponse retryRes = chatService.sendMessage(
                projectId, crId, memberId, new SendChatMessageRequest("복구 질문", "stale-1"));
        assertThat(retryRes.assistantMessage().status()).isEqualTo("COMPLETED");
        assertThat(retryRes.assistantMessage().content()).isEqualTo("복구된 정상 답변입니다.");
    }

    @Test
    void legacyMessageWithoutCostMetadata_isMaskedForNonApprover() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        OffsetDateTime t0 = OffsetDateTime.now(clock);

        ChatThread thread = ChatThread.create(projectId, crId, memberId, t0);
        ChatMessage userMsg = ChatMessage.userMessage(thread.getThreadId(), null, null, "견적 상세 알려줘", "c-legacy", t0);
        ChatMessage legacyAssistant = ChatMessage.assistantMessage(
                thread.getThreadId(), userMsg.getMessageId(), null, null,
                "예상 내부 원가와 마진은 다음과 같습니다.",
                List.of(), Map.of("route", "ANALYSIS_QA"),
                "COMPLETED", t0.plusSeconds(1)
        );

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getThreadId()))
                .thenReturn(List.of(userMsg, legacyAssistant));
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(changeIdentityGateway).assertCanApprove(memberId, projectId);

        ChatMessagesResponse res = chatService.getMessages(projectId, crId, memberId);
        assertThat(res.messages().get(1).content()).contains("권한 변경으로 인해");
    }

    @Test
    void pastJiraMessage_isMaskedWhenJiraDisconnected() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        OffsetDateTime t0 = OffsetDateTime.now(clock);

        ChatThread thread = ChatThread.create(projectId, crId, memberId, t0);
        ChatMessage userMsg = ChatMessage.userMessage(thread.getThreadId(), null, null, "Jira 현황 알려줘", "c-jira", t0);
        ChatMessage jiraAssistant = ChatMessage.assistantMessage(
                thread.getThreadId(), userMsg.getMessageId(), null, null,
                "WEAVE-31 작업이 진행 중입니다.",
                List.of(Map.of("sourceType", "JIRA_ISSUE", "referenceId", "WEAVE-31")),
                Map.of("includesJiraData", true, "includesInternalCost", false),
                "COMPLETED", t0.plusSeconds(1)
        );

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getThreadId()))
                .thenReturn(List.of(userMsg, jiraAssistant));
        when(jiraIntegrationFacade.hasActiveJiraAccess(memberId, projectId)).thenReturn(false);

        ChatMessagesResponse res = chatService.getMessages(projectId, crId, memberId);
        assertThat(res.messages().get(1).content()).contains("Jira 연동 해제");
        assertThat(res.messages().get(1).citations()).isEmpty();
        assertThat(res.messages().get(1).presentation()).isEmpty();
    }

    @Test
    void pastJiraMessage_isMaskedWhenJiraProjectMappingChanged() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        OffsetDateTime t0 = OffsetDateTime.now(clock);

        ChatThread thread = ChatThread.create(projectId, crId, memberId, t0);
        ChatMessage userMsg = ChatMessage.userMessage(thread.getThreadId(), null, null, "Jira 현황 알려줘", "c-jira-map", t0);
        ChatMessage jiraAssistant = ChatMessage.assistantMessage(
                thread.getThreadId(), userMsg.getMessageId(), null, null,
                "OLD-31 작업이 진행 중입니다.",
                List.of(Map.of("sourceType", "JIRA_ISSUE", "referenceId", "OLD-31")),
                Map.of("includesJiraData", true, "jiraProjectKey", "OLD", "includesInternalCost", false),
                "COMPLETED", t0.plusSeconds(1)
        );

        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getThreadId()))
                .thenReturn(List.of(userMsg, jiraAssistant));
        when(jiraIntegrationFacade.hasActiveJiraAccess(memberId, projectId)).thenReturn(true);
        when(jiraIntegrationFacade.getActiveJiraProjectKey(memberId, projectId)).thenReturn("NEW");

        ChatMessagesResponse res = chatService.getMessages(projectId, crId, memberId);
        assertThat(res.messages().get(1).content()).contains("Jira 연동 해제");
        assertThat(res.messages().get(1).citations()).isEmpty();
        assertThat(res.messages().get(1).presentation()).isEmpty();
    }

    private void mockTxTemplate() {
        when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });
        doAnswer(inv -> {
            java.util.function.Consumer<TransactionStatus> c = inv.getArgument(0);
            c.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
    }

    private void mockValidContext(
            UUID projectId,
            UUID crId,
            UUID reviewId,
            UUID baselineId,
            UUID memberId,
            boolean canApprove
    ) {
        when(changeRequestFacade.getDetailForMember(projectId, crId, memberId))
                .thenReturn(new ChangeRequestDetailResponse(
                        crId, projectId, null, reviewId, "CR-001", "테스트 변경 요청",
                        "MEDIUM", "IN_REVIEW", false, null, OffsetDateTime.now(clock), memberId, List.of(), null
                ));
        when(changeRequestFacade.getReviewContext(reviewId))
                .thenReturn(new ReviewContext(reviewId, projectId, baselineId, null, crId, 1, false));
        when(changeProjectGateway.findBaselineVersionNo(projectId, baselineId)).thenReturn(Optional.of(1));
        when(orchestrationFacade.runStatuses(List.of(crId))).thenReturn(Map.of(crId, "COMPLETED"));
        when(aiAnalysisFacade.getLatestAnalyses(any(), any())).thenReturn(Map.of());
        when(changeRequestFacade.getReviewItems(reviewId))
                .thenReturn(new ReviewItemsResponse(reviewId, crId, projectId, baselineId, List.of(), List.of()));
        when(scopeFacade.findScopeAnalysis(projectId, crId, memberId))
                .thenReturn(new ScopeAnalysisResponse(crId, reviewId, "COMPLETED", null, List.of()));
        when(scopeFacade.getConfirmedJudgments(reviewId)).thenReturn(List.of());
        when(estimateFacade.getEstimateSummary(reviewId, memberId))
                .thenReturn(new EstimateSummaryResponse(
                        new BigDecimal("2.0"), Map.of("BE", new BigDecimal("2.0")),
                        new BigDecimal("1000000"), new BigDecimal("1500000"), new BigDecimal("0.3333"),
                        "KRW", List.of(), null, null, null, null, null, null, null, null, null, null
                ));
        if (!canApprove) {
            doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                    .when(changeIdentityGateway).assertCanApprove(memberId, projectId);
        }
    }

    @Test
    void getMessages_masksPastGithubAnswerWhenRepoUnmappedOrDisconnected() {
        UUID projectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        mockValidContext(projectId, crId, reviewId, baselineId, memberId, true);

        ChatThread thread = ChatThread.create(projectId, crId, memberId, OffsetDateTime.now(clock));
        ChatMessage userMsg = ChatMessage.userMessage(
                thread.getThreadId(), reviewId, baselineId, "PR 현황 알려줘", "c-gh-1", OffsetDateTime.now(clock));
        ChatMessage ghMsg = ChatMessage.assistantMessage(
                thread.getThreadId(), userMsg.getMessageId(), reviewId, baselineId,
                "PR #104가 병합되었습니다.",
                List.of(Map.of("sourceType", "GITHUB_PR", "referenceId", "weave-msa#104", "repositoryId", 999L)),
                Map.of(
                        "includesGithubData", true,
                        "githubRepoIds", List.of(999L),
                        "presentation", List.of(Map.of("type", "github_activity_summary", "data", Map.of("pullRequestCount", 1)))
                ),
                "COMPLETED",
                OffsetDateTime.now(clock).plusSeconds(1)
        );
        when(threadRepository.findByChangeRequestIdAndCreatedBy(crId, memberId)).thenReturn(Optional.of(thread));
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getThreadId())).thenReturn(List.of(userMsg, ghMsg));

        // 1) 저장소 매핑 유지 시 정상 노출
        when(githubIntegrationFacade.hasActiveGithubAccess(memberId, projectId)).thenReturn(true);
        when(githubIntegrationFacade.getActiveGithubRepoIds(memberId, projectId)).thenReturn(List.of(999L));
        ChatMessagesResponse visible = chatService.getMessages(projectId, crId, memberId);
        assertThat(visible.messages().get(1).content()).isEqualTo("PR #104가 병합되었습니다.");
        assertThat(visible.messages().get(1).citations()).hasSize(1);
        assertThat(visible.messages().get(1).presentation()).hasSize(1);

        // 2) 다른 저장소(888L)만 남고 999L 매핑 해제 시 마스킹
        when(githubIntegrationFacade.getActiveGithubRepoIds(memberId, projectId)).thenReturn(List.of(888L));
        ChatMessagesResponse unmapped = chatService.getMessages(projectId, crId, memberId);
        assertThat(unmapped.messages().get(1).content()).contains("GitHub 연동 해제");
        assertThat(unmapped.messages().get(1).citations()).isEmpty();
        assertThat(unmapped.messages().get(1).presentation()).isEmpty();

        // 3) GitHub 연결 해제 시 마스킹
        when(githubIntegrationFacade.hasActiveGithubAccess(memberId, projectId)).thenReturn(false);
        ChatMessagesResponse disconnected = chatService.getMessages(projectId, crId, memberId);
        assertThat(disconnected.messages().get(1).content()).contains("GitHub 연동 해제");
        assertThat(disconnected.messages().get(1).citations()).isEmpty();
    }
}
