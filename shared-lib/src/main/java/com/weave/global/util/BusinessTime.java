package com.weave.global.util;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * 시각·날짜 기준.
 * <ul>
 *   <li>저장·응답하는 시각(created_at 등)은 UTC</li>
 *   <li>"오늘" 같은 업무 날짜(적용일 비교)는 한국 날짜 기준</li>
 * </ul>
 */
public final class BusinessTime {

    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");

    private BusinessTime() {
    }

    public static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    public static LocalDate today() {
        return LocalDate.now(BUSINESS_ZONE);
    }
}
