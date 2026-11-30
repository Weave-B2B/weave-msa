package com.weave.changerequest.dto;

import java.util.List;

/** 워크스페이스 전체 변경 요청 목록 (#124). 항목은 프로젝트 목록 항목에 프로젝트 이름·고객사를 더한다 */
public record WorkspaceChangeRequestListResponse(
        List<ItemResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {

    public record ItemResponse(
            ChangeRequestListResponse.ItemResponse request,
            String projectName,
            String customerName
    ) {
    }
}
