package com.weave.chat.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.chat.dto.ChatDtos.ChatAiRequest;
import com.weave.chat.dto.ChatDtos.ChatAiResponse;
import com.weave.chat.dto.ChatDtos.ChatCitationDto;
import com.weave.chat.dto.ChatDtos.ChatHistoryItem;
import com.weave.chat.dto.ChatDtos.ChatMessageDto;
import com.weave.chat.dto.ChatDtos.ChatMessagesResponse;
import com.weave.chat.dto.ChatDtos.ChatPresentationDto;
import com.weave.chat.dto.ChatDtos.SendChatMessageRequest;
import com.weave.chat.dto.ChatDtos.SendChatMessageResponse;
import com.weave.chat.entity.ChatMessage;
import com.weave.chat.entity.ChatThread;
import com.weave.chat.exception.ChatErrorCode;
import com.weave.chat.integration.ChatAiClient;
import com.weave.chat.repository.ChatMessageRepository;
import com.weave.chat.repository.ChatThreadRepository;
import com.weave.global.exception.BusinessException;
import com.weave.integration.facade.JiraIntegrationFacade;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatService {

    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_FAILED = "FAILED";
    private static final long PENDING_STALE_SECONDS = 90L;
    private static final String MASKED_SENSITIVE_CONTENT =
            "[권한 변경으로 인해 내부 원가·마진 정보가 포함된 이전 답변을 표시할 수 없습니다.]";
    private static final String MASKED_JIRA_CONTENT =
            "[Jira 연동 해제 또는 접근 권한 변경으로 인해 이전 Jira 조회 답변을 표시할 수 없습니다.]";
    private static final String STALE_PENDING_MESSAGE =
            "이전 응답 생성이 완료되지 않아 중단되었습니다. 다시 시도해 주세요.";

    private final ChangeIdentityGateway changeIdentityGateway;
    private final ChangeRequestFacade changeRequestFacade;
    private final ChatThreadRepository threadRepository;
    private final ChatMessageRepository messageRepository;
    private final ChatContextBuilder contextBuilder;
    private final ChatAiClient chatAiClient;
    private final JiraIntegrationFacade jiraIntegrationFacade;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ChatMessagesResponse getMessages(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        changeIdentityGateway.assertProjectAccess(actorMemberId, projectId);
        changeRequestFacade.getDetailForMember(projectId, changeRequestId, actorMemberId);

        Optional<ChatThread> threadOpt = threadRepository.findByChangeRequestIdAndCreatedBy(changeRequestId, actorMemberId);
        if (threadOpt.isEmpty()) {
            return new ChatMessagesResponse(null, projectId, changeRequestId, List.of());
        }
        boolean canViewCost = contextBuilder.canViewInternalCost(projectId, actorMemberId);
        boolean canViewJira = jiraIntegrationFacade.hasActiveJiraAccess(actorMemberId, projectId);
        String activeJiraProjectKey = canViewJira
                ? jiraIntegrationFacade.getActiveJiraProjectKey(actorMemberId, projectId)
                : null;
        OffsetDateTime now = OffsetDateTime.now(clock);
        ChatThread thread = threadOpt.get();
        List<ChatMessageDto> messages = messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getThreadId())
                .stream()
                .map(m -> toDto(m, canViewCost, canViewJira, activeJiraProjectKey, now))
                .toList();
        return new ChatMessagesResponse(thread.getThreadId(), projectId, changeRequestId, messages);
    }

    public SendChatMessageResponse sendMessage(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            SendChatMessageRequest request
    ) {
        changeIdentityGateway.assertProjectAccess(actorMemberId, projectId);
        ChatContextBuilder.BuiltContext built = contextBuilder.build(projectId, changeRequestId, actorMemberId);
        boolean canViewCost = contextBuilder.canViewInternalCost(projectId, actorMemberId);
        boolean canViewJira = jiraIntegrationFacade.hasActiveJiraAccess(actorMemberId, projectId);
        String activeJiraProjectKey = canViewJira
                ? jiraIntegrationFacade.getActiveJiraProjectKey(actorMemberId, projectId)
                : null;

        String trimmedQuestion = request.question().trim();
        String clientMsgId = (request.clientMessageId() == null || request.clientMessageId().isBlank())
                ? null
                : request.clientMessageId().trim();

        // 1. Short transaction: get/create thread, check idempotency, reserve PENDING assistant turn with row lock
        TurnPreparation prepared;
        try {
            prepared = transactionTemplate.execute(status ->
                    prepareTurn(projectId, changeRequestId, actorMemberId, built, trimmedQuestion, clientMsgId, canViewCost, canViewJira));
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ChatErrorCode.IN_PROGRESS);
        }

        if (prepared == null) {
            throw new IllegalStateException("Failed to prepare chat turn");
        }
        if (prepared.completedAssistant() != null) {
            OffsetDateTime now = OffsetDateTime.now(clock);
            return new SendChatMessageResponse(
                    prepared.threadId(),
                    toDto(prepared.userMessage(), canViewCost, canViewJira, activeJiraProjectKey, now),
                    toDto(prepared.completedAssistant(), canViewCost, canViewJira, activeJiraProjectKey, now)
            );
        }

        // 2. External HTTP call outside DB transaction
        ChatAiResponse aiResponse;
        try {
            ChatAiRequest aiRequest = new ChatAiRequest(
                    projectId.toString(),
                    changeRequestId.toString(),
                    built.reviewVersionId() != null ? built.reviewVersionId().toString() : null,
                    built.baselineId() != null ? built.baselineId().toString() : null,
                    actorMemberId.toString(),
                    trimmedQuestion,
                    prepared.history(),
                    built.analysisContext()
            );
            aiResponse = chatAiClient.answer(aiRequest);
        } catch (BusinessException ex) {
            markTurnFailed(prepared.threadId(), prepared.pendingAssistantId(), ex);
            throw ex;
        } catch (RuntimeException ex) {
            markTurnFailed(prepared.threadId(), prepared.pendingAssistantId(),
                    new BusinessException(ChatErrorCode.AI_UNAVAILABLE));
            throw new BusinessException(ChatErrorCode.AI_UNAVAILABLE);
        }

        // 3. Short transaction: finalize COMPLETED assistant message
        boolean includesCost = built.analysisContext().estimate() != null
                && (built.analysisContext().estimate().totalCost() != null
                || built.analysisContext().estimate().margin() != null);

        ChatMessage savedAssistant = transactionTemplate.execute(status -> {
            OffsetDateTime now = OffsetDateTime.now(clock);
            List<Map<String, Object>> citationMaps = aiResponse.citations() == null ? List.of()
                    : objectMapper.convertValue(aiResponse.citations(), new TypeReference<>() {});
            Map<String, Object> metadata = new LinkedHashMap<>();
            if (aiResponse.route() != null) metadata.put("route", aiResponse.route());
            if (aiResponse.groundingStatus() != null) metadata.put("groundingStatus", aiResponse.groundingStatus());
            if (aiResponse.resolvedQuestion() != null) metadata.put("resolvedQuestion", aiResponse.resolvedQuestion());
            metadata.put("usedAnalysis", aiResponse.usedAnalysis());
            metadata.put("usedDocumentSearch", aiResponse.usedDocumentSearch());
            metadata.put("usedJira", aiResponse.usedJira());
            if (aiResponse.requiredSources() != null && !aiResponse.requiredSources().isEmpty()) {
                metadata.put("requiredSources", aiResponse.requiredSources());
            }
            if (aiResponse.presentation() != null && !aiResponse.presentation().isEmpty()) {
                metadata.put("presentation", objectMapper.convertValue(aiResponse.presentation(), new TypeReference<List<Map<String, Object>>>() {}));
            }
            boolean includesJira = aiResponse.usedJira() || (aiResponse.citations() != null && aiResponse.citations().stream()
                    .anyMatch(c -> c.sourceType() != null && c.sourceType().startsWith("JIRA_")));
            if (includesJira) {
                metadata.put("includesJiraData", true);
                if (activeJiraProjectKey != null) {
                    metadata.put("jiraProjectKey", activeJiraProjectKey);
                }
            }
            metadata.put("includesInternalCost", includesCost);

            ChatMessage assistant = messageRepository.findById(prepared.pendingAssistantId())
                    .orElseGet(() -> ChatMessage.assistantMessage(
                            prepared.threadId(),
                            prepared.userMessage().getMessageId(),
                            built.reviewVersionId(),
                            built.baselineId(),
                            aiResponse.answer(),
                            citationMaps,
                            metadata,
                            STATUS_COMPLETED,
                            now
                    ));
            assistant.markCompleted(built.reviewVersionId(), built.baselineId(), aiResponse.answer(), citationMaps, metadata);
            ChatMessage persisted = messageRepository.save(assistant);
            threadRepository.findById(prepared.threadId()).ifPresent(t -> {
                t.touch(now);
                threadRepository.save(t);
            });
            return persisted;
        });

        OffsetDateTime now = OffsetDateTime.now(clock);
        boolean responseCanViewJira = canViewJira || aiResponse.usedJira();
        return new SendChatMessageResponse(
                prepared.threadId(),
                toDto(prepared.userMessage(), canViewCost, responseCanViewJira, activeJiraProjectKey, now),
                toDto(savedAssistant, canViewCost, responseCanViewJira, activeJiraProjectKey, now)
        );
    }

    private TurnPreparation prepareTurn(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            ChatContextBuilder.BuiltContext built,
            String trimmedQuestion,
            String clientMsgId,
            boolean canViewCost,
            boolean canViewJira
    ) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        ChatThread thread = threadRepository.findByChangeRequestIdAndCreatedBy(changeRequestId, actorMemberId)
                .orElseGet(() -> threadRepository.save(ChatThread.create(projectId, changeRequestId, actorMemberId, now)));

        if (clientMsgId != null) {
            Optional<ChatMessage> existingUser = messageRepository.findByThreadIdAndClientMessageId(thread.getThreadId(), clientMsgId);
            if (existingUser.isPresent()) {
                ChatMessage userMsg = existingUser.get();
                if (!trimmedQuestion.equals(userMsg.getContent())) {
                    throw new BusinessException(ChatErrorCode.CLIENT_MESSAGE_CONFLICT);
                }
                Optional<ChatMessage> linkedReply = messageRepository
                        .findForUpdateByThreadIdAndReplyToMessageId(thread.getThreadId(), userMsg.getMessageId());

                if (linkedReply.isPresent()) {
                    ChatMessage reply = linkedReply.get();
                    if (STATUS_COMPLETED.equals(reply.getStatus())) {
                        return new TurnPreparation(thread.getThreadId(), userMsg, reply, null, List.of());
                    }
                    if (STATUS_PENDING.equals(reply.getStatus()) && !isStalePending(reply, now)) {
                        throw new BusinessException(ChatErrorCode.IN_PROGRESS);
                    }
                    // FAILED or stale PENDING -> atomically transition to PENDING under row lock
                    reply.markPending(built.reviewVersionId(), built.baselineId(), now);
                    messageRepository.save(reply);
                    List<ChatHistoryItem> history = recentHistoryBefore(thread.getThreadId(), userMsg.getMessageId(), canViewCost, canViewJira);
                    return new TurnPreparation(thread.getThreadId(), userMsg, null, reply.getMessageId(), history);
                }

                List<ChatHistoryItem> history = recentHistoryBefore(thread.getThreadId(), userMsg.getMessageId(), canViewCost, canViewJira);
                ChatMessage pendingReply = messageRepository.save(ChatMessage.assistantMessage(
                        thread.getThreadId(), userMsg.getMessageId(),
                        built.reviewVersionId(), built.baselineId(),
                        "", List.of(), Map.of("pendingStartedAt", now.toString()), STATUS_PENDING, now
                ));
                return new TurnPreparation(thread.getThreadId(), userMsg, null, pendingReply.getMessageId(), history);
            }
        }

        List<ChatHistoryItem> history = recentHistoryBefore(thread.getThreadId(), null, canViewCost, canViewJira);
        ChatMessage savedUser = messageRepository.save(ChatMessage.userMessage(
                thread.getThreadId(),
                built.reviewVersionId(),
                built.baselineId(),
                trimmedQuestion,
                clientMsgId,
                now
        ));
        ChatMessage pendingReply = messageRepository.save(ChatMessage.assistantMessage(
                thread.getThreadId(),
                savedUser.getMessageId(),
                built.reviewVersionId(),
                built.baselineId(),
                "",
                List.of(),
                Map.of("pendingStartedAt", now.toString()),
                STATUS_PENDING,
                now.plusNanos(1_000_000)
        ));
        thread.touch(now);
        threadRepository.save(thread);
        return new TurnPreparation(thread.getThreadId(), savedUser, null, pendingReply.getMessageId(), history);
    }

    private void markTurnFailed(UUID threadId, UUID pendingAssistantId, BusinessException ex) {
        if (pendingAssistantId == null) return;
        transactionTemplate.executeWithoutResult(status ->
                messageRepository.findById(pendingAssistantId).ifPresent(msg -> {
                    msg.markFailed(ex.getErrorCode().getCode(), ex.getMessage());
                    messageRepository.save(msg);
                    threadRepository.findById(threadId).ifPresent(t -> {
                        t.touch(OffsetDateTime.now(clock));
                        threadRepository.save(t);
                    });
                })
        );
    }

    private boolean isStalePending(ChatMessage m, OffsetDateTime now) {
        if (!STATUS_PENDING.equals(m.getStatus())) {
            return false;
        }
        OffsetDateTime startedAt = m.getCreatedAt();
        Map<String, Object> meta = m.getMetadata();
        if (meta != null && meta.get("pendingStartedAt") instanceof String s) {
            try {
                startedAt = OffsetDateTime.parse(s);
            } catch (RuntimeException ignored) {
                // fallback to createdAt
            }
        }
        return startedAt != null && startedAt.plusSeconds(PENDING_STALE_SECONDS).isBefore(now);
    }

    private List<ChatHistoryItem> recentHistoryBefore(UUID threadId, UUID excludeUserMessageId, boolean canViewCost, boolean canViewJira) {
        List<ChatMessage> recentDesc = messageRepository.findTop10ByThreadIdAndStatusOrderByCreatedAtDesc(threadId, STATUS_COMPLETED);
        List<ChatMessage> chronological = new ArrayList<>(recentDesc);
        Collections.reverse(chronological);

        List<ChatHistoryItem> out = new ArrayList<>();
        for (ChatMessage m : chronological) {
            if (excludeUserMessageId != null && (excludeUserMessageId.equals(m.getMessageId())
                    || excludeUserMessageId.equals(m.getReplyToMessageId()))) {
                continue;
            }
            if (!canViewCost && isSensitiveCostMessage(m)) {
                continue;
            }
            if (!canViewJira && isSensitiveJiraMessage(m)) {
                continue;
            }
            out.add(new ChatHistoryItem(
                    "USER".equalsIgnoreCase(m.getRole()) ? "user" : "assistant",
                    m.getContent()
            ));
        }
        return out;
    }

    private boolean isSensitiveJiraMessage(ChatMessage m) {
        if (!"ASSISTANT".equalsIgnoreCase(m.getRole())) {
            return false;
        }
        Map<String, Object> meta = m.getMetadata();
        if (meta != null && Boolean.TRUE.equals(meta.get("includesJiraData"))) {
            return true;
        }
        if (m.getCitations() != null) {
            return m.getCitations().stream().anyMatch(c -> {
                Object st = c.get("sourceType");
                return st instanceof String s && s.startsWith("JIRA_");
            });
        }
        return false;
    }

    private boolean isSensitiveCostMessage(ChatMessage m) {
        if (!"ASSISTANT".equalsIgnoreCase(m.getRole())) {
            return false;
        }
        Map<String, Object> meta = m.getMetadata();
        if (meta != null && meta.containsKey("includesInternalCost")) {
            return Boolean.TRUE.equals(meta.get("includesInternalCost"));
        }
        // Fail-closed policy for legacy messages saved before includesInternalCost metadata existed
        String content = m.getContent() == null ? "" : m.getContent();
        if (content.contains("원가") || content.contains("마진") || content.contains("totalCost") || content.contains("internalAmount")) {
            return true;
        }
        if (m.getCitations() != null) {
            return m.getCitations().stream().anyMatch(c -> "ESTIMATE".equals(c.get("sourceType")));
        }
        return false;
    }

    private boolean isJiraMappingMismatch(ChatMessage m, String activeJiraProjectKey) {
        Map<String, Object> meta = m.getMetadata();
        if (meta == null || activeJiraProjectKey == null) {
            return false;
        }
        Object savedKey = meta.get("jiraProjectKey");
        return savedKey instanceof String s && !s.isBlank() && !s.equals(activeJiraProjectKey);
    }

    private ChatMessageDto toDto(ChatMessage m, boolean canViewCost, boolean canViewJira, String activeJiraProjectKey, OffsetDateTime now) {
        boolean costMasked = !canViewCost && isSensitiveCostMessage(m);
        boolean jiraMasked = (!canViewJira || isJiraMappingMismatch(m, activeJiraProjectKey)) && isSensitiveJiraMessage(m);
        boolean masked = costMasked || jiraMasked;
        boolean stalePending = isStalePending(m, now);
        List<ChatCitationDto> citations = masked || stalePending || m.getCitations() == null ? List.of()
                : objectMapper.convertValue(m.getCitations(), new TypeReference<>() {});
        Map<String, Object> meta = m.getMetadata() == null ? Map.of() : m.getMetadata();
        List<ChatPresentationDto> presentation = masked || stalePending || !(meta.get("presentation") instanceof List<?>)
                ? List.of()
                : objectMapper.convertValue(meta.get("presentation"), new TypeReference<>() {});
        String route = meta.get("route") instanceof String s ? s : null;
        String groundingStatus = meta.get("groundingStatus") instanceof String s ? s : null;
        String status = stalePending ? STATUS_FAILED : m.getStatus();
        String content = costMasked ? MASKED_SENSITIVE_CONTENT
                : (jiraMasked ? MASKED_JIRA_CONTENT : (stalePending ? STALE_PENDING_MESSAGE : m.getContent()));
        return new ChatMessageDto(
                m.getMessageId(),
                m.getRole(),
                content,
                m.getReviewVersionId(),
                m.getBaselineId(),
                citations,
                presentation,
                route,
                groundingStatus,
                status,
                m.getClientMessageId(),
                m.getReplyToMessageId(),
                m.getCreatedAt()
        );
    }

    private record TurnPreparation(
            UUID threadId,
            ChatMessage userMessage,
            ChatMessage completedAssistant,
            UUID pendingAssistantId,
            List<ChatHistoryItem> history
    ) {
    }
}
