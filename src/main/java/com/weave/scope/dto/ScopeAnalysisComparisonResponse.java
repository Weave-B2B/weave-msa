package com.weave.scope.dto;

import java.util.List;
import java.util.UUID;

/**
 * C-12 범위 분석 결과 비교 응답. 두 분석의 같은 항목을 stableItemKey로 맞춰 라벨·근거 차이를 보여 준다
 */
public record ScopeAnalysisComparisonResponse(
        UUID changeRequestId,
        // 비교 기준(이전) 분석. 완료된 분석이 2개 미만이면 null
        ScopeAnalysisResponse.Analysis base,
        // 비교 대상(최근) 분석. 완료된 분석이 없으면 null
        ScopeAnalysisResponse.Analysis target,
        // base·target이 모두 있을 때만 채운다. target 결과 순서, 그 뒤에 base에만 있는 항목
        List<Item> items
) {

    public enum Change {
        ADDED,             // target에만 있음 (새 항목)
        REMOVED,           // base에만 있음 (빠진 항목)
        LABEL_CHANGED,     // 라벨이 바뀜 (근거 차이도 함께)
        EVIDENCE_CHANGED,  // 라벨은 같고 근거만 바뀜
        UNCHANGED
    }

    public record Item(
            // 검토 버전이 바뀌어도 같은 항목이면 같은 값 (B request_item.stable_item_key)
            UUID stableItemKey,
            Change change,
            // base 분석의 항목. ADDED면 null
            Side base,
            // target 분석의 항목. REMOVED면 null
            Side target,
            // target에만 있는 근거 (같은 문서 청크 기준)
            List<Evidence> addedEvidences,
            // base에만 있는 근거
            List<Evidence> removedEvidences
    ) {
    }

    public record Side(
            UUID requestItemId,
            AiScopeLabel label
    ) {
    }

    public record Evidence(
            UUID itemEvidenceId,
            UUID documentChunkId,
            String quote,
            // 인용 위치 (A 문서 청크). 청크를 찾지 못하면 null
            EvidenceDetailResponse.Source source
    ) {
    }
}
