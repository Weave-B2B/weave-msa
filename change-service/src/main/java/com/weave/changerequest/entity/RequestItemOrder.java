package com.weave.changerequest.entity;

import java.time.OffsetDateTime;

/**
 * 항목은 created_at, request_item_id 순으로 읽는다. 한 번에 저장한 항목이 같은 시각이면 UUID 순서가 되어
 * AI가 나눈 순서와 화면 번호가 어긋난다. 같은 묶음 안에서는 입력 순서대로 1µs씩 늦춰 저장 순서를 보존한다.
 * 임시 대응이며, 명시적 순서 값(sort_order) 도입 전까지 쓴다.
 */
public final class RequestItemOrder {
    private RequestItemOrder() {
    }

    public static OffsetDateTime at(OffsetDateTime base, int index) {
        return base.plusNanos(1_000L * index);
    }
}
