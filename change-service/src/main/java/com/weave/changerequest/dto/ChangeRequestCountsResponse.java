package com.weave.changerequest.dto;

/** openChangeCount: 끝나지 않은 요청 중 변경요청 수 (나머지는 문의·일정, #147) */
public record ChangeRequestCountsResponse(long openCount, long totalCount, long openChangeCount) {
}
