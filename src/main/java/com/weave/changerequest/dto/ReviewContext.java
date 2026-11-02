package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ReviewContext(
        UUID reviewVersionId,
        UUID projectId,
        UUID baselineId,
        OffsetDateTime frozenAt,
        UUID changeRequestId,
        Integer reviewVersionNo,
        boolean latestFrozenVersion
) {

    /** 기존 호출 호환용. 추가 정보는 조회하지 않으므로 최신 여부를 보장하지 않는다. */
    public ReviewContext(
            UUID reviewVersionId,
            UUID projectId,
            UUID baselineId,
            OffsetDateTime frozenAt
    ) {
        this(reviewVersionId, projectId, baselineId, frozenAt, null, null, false);
    }

    public ReviewContext(
            UUID reviewVersionId,
            UUID projectId,
            UUID baselineId
    ) {
        this(reviewVersionId, projectId, baselineId, null);
    }

    public boolean frozen() {
        return frozenAt != null;
    }
}
