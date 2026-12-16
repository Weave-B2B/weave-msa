package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ReviewDetailResponse(
        UUID reviewVersionId,
        UUID changeRequestId,
        UUID projectId,
        UUID baselineId,
        Integer reviewVersionNo,
        String reviewStatus,
        OffsetDateTime frozenAt,
        OffsetDateTime createdAt,
        UUID createdBy,
        List<ItemResponse> items,
        List<QuestionResponse> questions,
        long itemRevision,
        List<ItemResponse> retiredItems,
        long questionRevision,
        List<QuestionResponse> retiredQuestions
) {

    public record ItemResponse(
            UUID requestItemId,
            UUID stableItemKey,
            UUID requestSourceId,
            String itemType,
            String content,
            Integer sourceStart,
            Integer sourceEnd,
            String itemOrigin,
            String editReason,
            OffsetDateTime createdAt,
            UUID createdBy,
            OffsetDateTime retiredAt,
            UUID retiredBy,
            String retirementReason,
            List<UUID> predecessorItemIds,
            String changeKind,
            // 고객 의도. null이면 이전 기준으로 분석된 항목(재분석 권장)
            String intent
    ) {
    }

    public record QuestionResponse(
            UUID questionAnswerId,
            UUID requestItemId,
            String question,
            String answer,
            String questionStatus,
            OffsetDateTime answeredAt,
            OffsetDateTime createdAt,
            UUID stableQuestionKey,
            UUID previousQuestionAnswerId,
            UUID createdBy,
            UUID answeredBy,
            boolean retired,
            OffsetDateTime retiredAt,
            UUID retiredBy,
            String retirementReason
    ) {
    }
}