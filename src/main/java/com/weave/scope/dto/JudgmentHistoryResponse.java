package com.weave.scope.dto;

import com.weave.scope.entity.enums.EvidenceOrigin;
import com.weave.scope.entity.enums.ScopeStatus;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * C-10 범위 판단 이력 조회 응답
 */
public record JudgmentHistoryResponse(
        UUID requestItemId,
        // 최신순. 첫 번째가 현재 판단
        List<Judgment> judgments
) {

    public record Judgment(
            UUID pmJudgmentId,
            // 판단 번호: 가장 오래된 판단이 1. 저장하지 않고 조회할 때 계산
            int version,
            ScopeStatus scopeStatus,
            String judgmentReason,
            UUID judgedBy,
            OffsetDateTime judgedAt,
            List<Evidence> evidences
    ) {
    }

    public record Evidence(
            UUID itemEvidenceId,
            UUID documentChunkId,
            String quote,
            EvidenceOrigin evidenceOrigin,
            // 판단 이후에 제외됐는지. 제외됐으면 아래 세 값이 채워진다 (아니면 null)
            boolean excluded,
            OffsetDateTime excludedAt,
            UUID excludedBy,
            String exclusionReason
    ) {
    }
}
