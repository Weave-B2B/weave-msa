package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 변경 요청 제목과 가장 최근 원문. AI 분석 요청을 만들 때 다른 파트가 사용한다.
 * 원문이 하나도 없으면 requestSourceId·originalText·receivedAt이 null이다.
 */
public record ChangeRequestSourceContext(
        UUID changeRequestId,
        UUID projectId,
        String changeRequestTitle,
        UUID requestSourceId,
        String originalText,
        OffsetDateTime receivedAt
) {
    public boolean hasSource() {
        return requestSourceId != null;
    }
}
