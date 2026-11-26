package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 자동 수집 회신의 Agent 1 맥락 (#111). 최신 원문(분석 대상)을 뺀 같은 CR의 이전 원문과 현재 유효 항목.
 */
public record ExternalThreadContext(List<Message> messages, List<Item> items) {

    public record Message(String messageId, OffsetDateTime receivedAt, String text) {
    }

    public record Item(UUID requestItemId, String itemType, String content) {
    }
}
