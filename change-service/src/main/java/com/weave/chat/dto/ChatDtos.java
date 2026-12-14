package com.weave.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ChatDtos {
    private ChatDtos() {
    }

    public record SendChatMessageRequest(
            @NotBlank(message = "질문을 입력해 주세요.")
            @Size(max = 4000, message = "질문은 4000자 이하로 입력해 주세요.")
            String question,
            @Size(max = 100)
            String clientMessageId
    ) {
    }

    public record ChatCitationDto(
            String sourceType,
            String documentId,
            String documentTitle,
            String documentVersionId,
            Integer documentVersionNo,
            Integer baselineVersionNo,
            Integer pageNumber,
            String sectionId,
            String documentChunkId,
            String quote,
            String explanation,
            Boolean verified,
            String referenceId,
            String label,
            String url,
            String status,
            String assignee,
            String updatedAt,
            String issueType,
            String repo,
            Long repositoryId,
            String mergedAt,
            List<String> issueKeys
    ) {
        public ChatCitationDto(
                String sourceType,
                String documentId,
                String documentTitle,
                String documentVersionId,
                Integer documentVersionNo,
                Integer baselineVersionNo,
                Integer pageNumber,
                String sectionId,
                String documentChunkId,
                String quote,
                String explanation,
                Boolean verified,
                String referenceId,
                String label,
                String url,
                String status,
                String assignee,
                String updatedAt,
                String issueType
        ) {
            this(sourceType, documentId, documentTitle, documentVersionId, documentVersionNo,
                    baselineVersionNo, pageNumber, sectionId, documentChunkId, quote, explanation,
                    verified, referenceId, label, url, status, assignee, updatedAt, issueType,
                    null, null, null, null);
        }
    }

    public record ChatPresentationDto(
            String type,
            Map<String, Object> data
    ) {
    }

    public record ChatMessageDto(
            UUID messageId,
            String role,
            String content,
            UUID reviewVersionId,
            UUID baselineId,
            List<ChatCitationDto> citations,
            List<ChatPresentationDto> presentation,
            String route,
            String groundingStatus,
            String status,
            String clientMessageId,
            UUID replyToMessageId,
            OffsetDateTime createdAt
    ) {
    }

    public record ChatMessagesResponse(
            UUID threadId,
            UUID projectId,
            UUID changeRequestId,
            List<ChatMessageDto> messages
    ) {
    }

    public record SendChatMessageResponse(
            UUID threadId,
            ChatMessageDto userMessage,
            ChatMessageDto assistantMessage
    ) {
    }

    // ---- AI Server Internal API DTOs ----

    public record ChatHistoryItem(String role, String content) {
    }

    public record ChatContextEvidence(
            String docId,
            String documentTitle,
            Integer documentVersionNo,
            Integer page,
            String sectionId,
            String chunkId,
            String quote,
            Boolean verified
    ) {
    }

    public record ChatContextItem(
            String requestItemId,
            String itemType,
            String content,
            String changeKind,
            String aiScopeLabel,
            String aiRationale,
            String aiEvidenceLevel,
            List<String> aiMissingInfo,
            List<String> aiUncertainties,
            String aiApprovedChangeRef,
            List<ChatContextEvidence> aiEvidences,
            String pmScopeStatus,
            String pmJudgmentReason
    ) {
    }

    public record ChatContextEstimateLine(
            String estimateLineId,
            String requestItemId,
            String jobRoleCode,
            String task,
            BigDecimal estimatedMd,
            Boolean billable,
            String assumptions,
            String estimateStatus
    ) {
    }

    public record ChatContextEstimate(
            BigDecimal totalMd,
            Map<String, BigDecimal> mdByRole,
            String currency,
            BigDecimal totalCost,
            BigDecimal totalPrice,
            BigDecimal margin,
            BigDecimal supplyAmount,
            BigDecimal vatAmount,
            BigDecimal totalWithVat,
            String estimationBasisNotes,
            List<ChatContextEstimateLine> lines
    ) {
    }

    public record ChatAnalysisContext(
            String crNumber,
            String title,
            String originalText,
            String progressStatus,
            Integer reviewVersionNo,
            String reviewStatus,
            Integer baselineVersionNo,
            String analysisRunStatus,
            String decompositionStatus,
            String scopeAnalysisStatus,
            String impactAnalysisStatus,
            List<ChatContextItem> items,
            ChatContextEstimate estimate
    ) {
    }

    public record ChatAiRequest(
            String projectId,
            String changeRequestId,
            String reviewVersionId,
            String baselineId,
            String actorMemberId,
            String question,
            List<ChatHistoryItem> conversationHistory,
            ChatAnalysisContext analysisContext
    ) {
    }

    public record ChatAiResponse(
            String answer,
            String route,
            String resolvedQuestion,
            List<ChatCitationDto> citations,
            List<ChatPresentationDto> presentation,
            List<String> requiredSources,
            boolean usedAnalysis,
            boolean usedDocumentSearch,
            boolean usedJira,
            Boolean usedGithub,
            String groundingStatus
    ) {
        public ChatAiResponse(
                String answer,
                String route,
                String resolvedQuestion,
                List<ChatCitationDto> citations,
                List<ChatPresentationDto> presentation,
                List<String> requiredSources,
                boolean usedAnalysis,
                boolean usedDocumentSearch,
                boolean usedJira,
                String groundingStatus
        ) {
            this(answer, route, resolvedQuestion, citations, presentation, requiredSources,
                    usedAnalysis, usedDocumentSearch, usedJira, false, groundingStatus);
        }

        public boolean isUsedGithub() {
            return Boolean.TRUE.equals(usedGithub);
        }
    }
}
