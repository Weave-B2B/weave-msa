package com.weave.changerequest.dto;

import java.util.UUID;

/**
 * 외부 메일 원문 등록 결과 (#111).
 *
 * @param reply            기존 스레드 CR에 붙인 회신이면 true
 * @param reviewVersionId  Agent 1 분해를 요청할 초안 검토 버전
 * @param progressStatus   등록 시점의 CR 진행 상태
 */
public record ExternalMailIntakeResult(
        UUID projectId,
        UUID changeRequestId,
        UUID requestSourceId,
        UUID reviewVersionId,
        boolean reply,
        String progressStatus
) {
}
