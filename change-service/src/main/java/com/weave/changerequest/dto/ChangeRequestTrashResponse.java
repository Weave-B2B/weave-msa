package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 휴지통 변경 요청. usedInProposal이면 제안·합의 기록을 지키기 위해 완전 삭제할 수 없다 */
public record ChangeRequestTrashResponse(UUID changeRequestId, String crNumber, String title, String aiTitle,
                                         String requester, String channel, OffsetDateTime receivedAt,
                                         OffsetDateTime deletedAt, boolean usedInProposal) {
}
