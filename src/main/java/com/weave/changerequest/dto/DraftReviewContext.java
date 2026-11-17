package com.weave.changerequest.dto;

import java.util.UUID;

/** 수정 가능한(동결 전, DRAFT) 검토 버전 정보. */
public record DraftReviewContext(
        UUID reviewVersionId,
        long itemRevision
) {
}
