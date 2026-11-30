package com.weave.changerequest.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * 워크스페이스 전체 변경 요청 목록 조건 (#124).
 *
 * @param projectIds 프로젝트 필터. 비우면 접근 가능한 프로젝트 전체, 접근 권한이 없는 ID는 무시한다
 * @param keyword 제목·요청번호·요청자 검색어
 * @param sort NEWEST(기본, 최신순) / OLDEST(오래된순)
 */
public record WorkspaceChangeRequestListQuery(
        List<UUID> projectIds,
        @Size(max = 500) String keyword,
        @Size(max = 30) String progressStatus,
        String sort,
        @Min(0) Integer page,
        @Min(1) @Max(100) Integer size
) {

    public WorkspaceChangeRequestListQuery {
        projectIds = projectIds == null ? List.of() : List.copyOf(projectIds);
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
        progressStatus = progressStatus == null || progressStatus.isBlank() ? null : progressStatus.strip();
        sort = sort == null || sort.isBlank() ? "NEWEST" : sort.strip().toUpperCase(java.util.Locale.ROOT);
        page = page == null ? 0 : page;
        size = size == null ? 20 : size;
    }

    public boolean oldestFirst() {
        return "OLDEST".equals(sort);
    }
}
