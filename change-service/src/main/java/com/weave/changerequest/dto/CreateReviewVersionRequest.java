package com.weave.changerequest.dto;

import java.util.UUID;

/** 최초 생성은 null, 복사 생성은 현재 동결 버전 ID를 전달한다. */
public record CreateReviewVersionRequest(UUID sourceReviewVersionId) {
}
