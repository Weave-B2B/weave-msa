package com.weave.scope.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * ScopeFacade.getConfirmedJudgments 결과. 요청 항목 하나의 현재 범위 판단 (E 협의안 작성용)
 * 판단이 없는 항목은 pmJudgmentId부터 judgedAt까지 null
 */
public record ConfirmedJudgmentView(
        UUID requestItemId,
        // 검토 버전이 바뀌어도 같은 항목이면 같은 값 (request_item.stable_item_key)
        UUID stableItemKey,
        // E가 협의안에 기록해 두고 나중에 판단이 바뀌었는지 비교하는 값
        UUID pmJudgmentId,
        ScopeStatus scopeStatus,
        String judgmentReason,
        // AI가 approved_change 라벨과 함께 준 변경합의서 참조 (검토 버전의 가장 최근 완료 범위 분석, 결과 수신 때 E로 확인된 값). 없으면 null
        String approvedChangeRef,
        OffsetDateTime judgedAt
) {
}
