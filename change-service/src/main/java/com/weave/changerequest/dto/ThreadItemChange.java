package com.weave.changerequest.dto;

import java.util.UUID;

/**
 * 회신 분석 결과 항목 1개와 기존 항목과의 관계 (#111).
 *
 * @param action       NEW·UPDATE·RETRACT
 * @param targetItemId UPDATE·RETRACT 대상 request_item_id (NEW는 null)
 * @param item         저장할 항목 (RETRACT는 내용을 저장하지 않는다)
 */
public record ThreadItemChange(Action action, UUID targetItemId, SaveRequestItemsRequest.Item item) {

    public enum Action { NEW, UPDATE, RETRACT }
}
