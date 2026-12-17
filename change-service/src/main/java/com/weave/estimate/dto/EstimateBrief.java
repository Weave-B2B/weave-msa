package com.weave.estimate.dto;

import java.math.BigDecimal;

/**
 * 목록 카드용 산정 요약 (현재 검토 버전의 산정 라인 합계).
 *
 * @param totalCost 내부 원가 합계. 통화를 확인하지 못했거나 열람 권한이 없으면 null
 * @param confirmed 모든 산정 라인이 확정(CONFIRMED)이면 true. AI 초안이 섞여 있으면 false
 */
public record EstimateBrief(BigDecimal totalMd, BigDecimal totalHours, BigDecimal totalCost, String currency,
                            boolean confirmed) {

    public EstimateBrief withoutCost() {
        return new EstimateBrief(totalMd, totalHours, null, currency, confirmed);
    }
}
