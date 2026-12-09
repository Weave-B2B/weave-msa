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
import com.weave.chat.dto.ChatDtos.SendChatMessageRequest;
import com.weave.chat.dto.ChatDtos.SendChatMessageResponse;
import com.weave.chat.entity.ChatMessage;
import com.weave.chat.entity.ChatThread;
import com.weave.chat.exception.ChatErrorCode;
import com.weave.chat.integration.ChatAiClient;
import com.weave.chat.repository.ChatMessageRepository;
import com.weave.chat.repository.ChatThreadRepository;
import com.weave.global.exception.BusinessException;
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
    private static final String MASKED_SENSITIVE_CONTENT =
            "[권한 변경으로 인해 내부 원가·마진 정보가 포함된 이전 답변을 표시할 수 없습니다.]";

    private final ChangeIdentityGateway changeIdentityGateway;
    private final ChangeRequestFacade changeRequestFacade;
    private final ChatThreadRepository threadRepository;
    private final ChatMessageRepository messageRepository;
    private final ChatContextBuilder contextBuilder;
    private final ChatAiClient chatAiClient;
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
        ChatThread thread = threadOpt.get();
        List<ChatMessageDto> messages = messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getThreadId())
                .stream()
                .map(m -> toDto(m, canViewCost))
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

        String trimmedQuestion = request.question().trim();
        String clientMsgId = (request.clientMessageId() == null || request.clientMessageId().isBlank())
                ? null
                : request.clientMessageId().trim();

        // 1. Short transaction: get/create thread, check idempotency, reserve PENDING assistant turn
        TurnPreparation prepared;
        try {
            prepared = transactionTemplate.execute(status ->
                    prepareTurn(projectId, changeRequestId, actorMemberId, built, trimmedQuestion, clientMsgId, canViewCost));
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ChatErrorCode.IN_PROGRESS);
        }

        if (prepared == null) {
            throw new IllegalStateException("Failed to prepare chat turn");
        }
        if (prepared.completedAssistant() != null) {
            return new SendChatMessageResponse(
                    prepared.threadId(),
                    toDto(prepared.userMessage(), canViewCost),
                    toDto(prepared.completedAssistant(), canViewCost)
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
            if (includesCost) metadata.put("includesInternalCost", true);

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

        return new SendChatMessageResponse(
                prepared.threadId(),
                toDto(prepared.userMessage(), canViewCost),
                toDto(savedAssistant, canViewCost)
        );
    }

    private TurnPreparation prepareTurn(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            ChatContextBuilder.BuiltContext built,
            String trimmedQuestion,
            String clientMsgId,
            boolean canViewCost
    ) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        ChatThread thread = threadRepository.findByChangeRequestIdAndCreatedBy(changeRequestId, actorMemberId)
                .orElseGet(() -> threadRepository.save(ChatThread.create(projectId, changeRequestId, actorMemberId, now)));

        if (clientMsgId != null) {
            Optional<ChatMessage> existingUser = messageRepository.findByThreadIdAndClientMessageId(thread.getThreadId(), clientMsgId);
            if (existingUser.isPresent()) {
                ChatMessage userMsg = existingUser.get();
                Optional<ChatMessage> linkedReply = messageRepository
                        .findByThreadIdAndReplyToMessageId(thread.getThreadId(), userMsg.getMessageId());

                if (linkedReply.isPresent()) {
                    ChatMessage reply = linkedReply.get();
                    if (STATUS_COMPLETED.equals(reply.getStatus())) {
                        return new TurnPreparation(thread.getThreadId(), userMsg, reply, null, List.of());
                    }
                    if (STATUS_PENDING.equals(reply.getStatus())) {
                        throw new BusinessException(ChatErrorCode.IN_PROGRESS);
                    }
                    // FAILED -> reset to PENDING for safe retry
                    reply.markPending(built.reviewVersionId(), built.baselineId());
                    messageRepository.save(reply);
                    List<ChatHistoryItem> history = recentHistoryBefore(thread.getThreadId(), userMsg.getMessageId(), canViewCost);
                    return new TurnPreparation(thread.getThreadId(), userMsg, null, reply.getMessageId(), history);
                }

                List<ChatHistoryItem> history = recentHistoryBefore(thread.getThreadId(), userMsg.getMessageId(), canViewCost);
                ChatMessage pendingReply = messageRepository.save(ChatMessage.assistantMessage(
                        thread.getThreadId(), userMsg.getMessageId(),
                        built.reviewVersionId(), built.baselineId(),
                        "", List.of(), Map.of(), STATUS_PENDING, now
                ));
                return new TurnPreparation(thread.getThreadId(), userMsg, null, pendingReply.getMessageId(), history);
            }
        }

        List<ChatHistoryItem> history = recentHistoryBefore(thread.getThreadId(), null, canViewCost);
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
                Map.of(),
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

    private List<ChatHistoryItem> recentHistoryBefore(UUID threadId, UUID excludeUserMessageId, boolean canViewCost) {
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
            out.add(new ChatHistoryItem(
                    "USER".equalsIgnoreCase(m.getRole()) ? "user" : "assistant",
                    m.getContent()
            ));
        }
        return out;
    }

    private boolean isSensitiveCostMessage(ChatMessage m) {
        Map<String, Object> meta = m.getMetadata();
        return meta != null && Boolean.TRUE.equals(meta.get("includesInternalCost"));
    }

    private ChatMessageDto toDto(ChatMessage m, boolean canViewCost) {
        boolean masked = !canViewCost && isSensitiveCostMessage(m);
        List<ChatCitationDto> citations = masked || m.getCitations() == null ? List.of()
                : objectMapper.convertValue(m.getCitations(), new TypeReference<>() {});
        Map<String, Object> meta = m.getMetadata() == null ? Map.of() : m.getMetadata();
        String route = meta.get("route") instanceof String s ? s : null;
        String groundingStatus = meta.get("groundingStatus") instanceof String s ? s : null;
        String content = masked ? MASKED_SENSITIVE_CONTENT : m.getContent();
        return new ChatMessageDto(
                m.getMessageId(),
                m.getRole(),
                content,
                m.getReviewVersionId(),
                m.getBaselineId(),
                citations,
                route,
                groundingStatus,
                m.getStatus(),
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
