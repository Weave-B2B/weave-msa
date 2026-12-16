package com.weave.changerequest.service;

import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.entity.RequestItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RequestItemIntentTest {

    @Test
    @DisplayName("저장 intent: 요청 값 > 같은 유형 기존 항목 값 유지 > 유형 기본값 (#127)")
    void resolvesIntent() {
        RequestItem confirmation = item("function", "confirmation");
        RequestItem legacy = item("question", null);

        assertThat(RequestItemService.resolveIntent(confirmation, input("function", "defect"))).isEqualTo("defect");
        assertThat(RequestItemService.resolveIntent(confirmation, input("function", null))).isEqualTo("confirmation");
        assertThat(RequestItemService.resolveIntent(legacy, input("question", null))).isNull();
        assertThat(RequestItemService.resolveIntent(confirmation, input("deadline", null))).isEqualTo("inform");
        assertThat(RequestItemService.resolveIntent(null, input("function", null))).isEqualTo("change_request");
    }

    private static RequestItem item(String type, String intent) {
        return RequestItem.createManual(null, null, UUID.randomUUID(), type, null, intent, "항목", null, null,
                "사유", List.of(), OffsetDateTime.now(), null);
    }

    private static SaveRequestItemsRequest.Item input(String type, String intent) {
        return new SaveRequestItemsRequest.Item(null, type, "항목", null, null, null, List.of(), null, intent);
    }
}
