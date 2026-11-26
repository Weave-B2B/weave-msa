package com.weave.project.dto;

import java.util.UUID;

/** A-19 기준선을 바꾸기 전 확인 창 — 이 기준선으로 검토 중인(종료·취소 아닌) 변경 요청 수 (B) */
public record ReanalysisTargetResponse(UUID baselineId, Integer baselineVersionNo, long reanalysisTargetCount) {
}
