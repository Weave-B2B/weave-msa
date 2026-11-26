package com.weave.project.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * A-03 프로젝트 목록 상단 요약 카드 — 화면 기준 (확인 필요 / 처리 중 / 고객 협의 중 / 미청구).
 * 다른 파트(B·C·E·F) 요약 메서드가 없는 값은 null이다 (0과 구분).
 */
public record ProjectListSummaryResponse(
        NeedsReview needsReview,
        InProgress inProgress,
        Negotiating negotiating,
        /** 미청구 — 통화별. F 연결 전에는 빈 목록 */
        List<Unbilled> unbilled
) {
    /** 확인 필요 N건 — AI 검토 n건 · 승인 n건 (B·C 연결 전 null) */
    public record NeedsReview(Long count, Long aiReviewCount, Long approvalCount) {
    }

    /** 처리 중 N건 — n개 프로젝트에서 진행 중 (B: 종료·취소되지 않은 변경 요청) */
    public record InProgress(Long count, Long projectCount) {
    }

    /** 고객 협의 중 N건 — 답변 대기 n건 (E 연결 전 null) */
    public record Negotiating(Long count, Long awaitingReplyCount) {
    }

    /** 미청구 금액 — 청구 가능 n건 */
    public record Unbilled(String currency, BigDecimal amount, Long billableCount) {
    }
}
