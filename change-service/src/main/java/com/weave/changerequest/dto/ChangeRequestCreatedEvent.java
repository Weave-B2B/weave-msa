package com.weave.changerequest.dto;

import java.util.UUID;

/** 화면에서 변경 요청을 직접 등록했을 때. 메일 자동 수집 요청은 Agent 1 분해 후 따로 시작한다 */
public record ChangeRequestCreatedEvent(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
}
