package com.weave.changerequest.dto;

import java.util.List;
import java.util.UUID;

/**
 * 완료된 요청에 고객이 다시 회신해 새로 만든 요청의 Agent 1 맥락 (#163).
 * 같은 스레드의 이전 완료 요청과 그 고객 메일(요약). 기존 항목은 주지 않는다(새 요청의 항목은 새 메일에서만 만든다)
 */
public record PreviousRequestContext(UUID changeRequestId, List<ExternalThreadContext.Message> customerMessages) {
}
