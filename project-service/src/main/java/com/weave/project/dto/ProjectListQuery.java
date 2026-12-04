package com.weave.project.dto;

import java.time.YearMonth;

/**
 * A-02·A-03·A-05 공통 조회 조건 (홈 화면 필터).
 *
 * @param scope        조회 범위 (기본 ALL)
 * @param tab          탭 (기본 ALL). 요약 카드·탭 건수에는 적용하지 않는다
 * @param customerName 고객사 (정확히 일치)
 * @param period       기간 (yyyy-MM). 그 달과 프로젝트 기간이 겹치면 포함
 * @param keyword      프로젝트명·고객사 검색 (대소문자 무시, 부분 일치)
 */
public record ProjectListQuery(ProjectScope scope, ProjectListTab tab, String customerName, YearMonth period,
                               String keyword, com.weave.project.entity.enums.ContractType contractType, ProjectListSort sort) {
    public ProjectListQuery(ProjectScope scope, ProjectListTab tab, String customerName, YearMonth period, String keyword) {
        this(scope, tab, customerName, period, keyword, null, null);
    }

    public ProjectListQuery {
        sort = sort == null ? ProjectListSort.RECENTLY_VIEWED : sort;
        scope = scope == null ? ProjectScope.ALL : scope;
        tab = tab == null ? ProjectListTab.ALL : tab;
        customerName = customerName == null || customerName.isBlank() ? null : customerName.trim();
        keyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
    }
}
