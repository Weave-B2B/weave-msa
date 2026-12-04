package com.weave.project.dto;

/** 홈 프로젝트 목록 탭 — IN_PROGRESS: 준비 중·진행 중, COMPLETED: 완료, ALL: 취소 포함 전체 */
public enum ProjectListTab {
    IN_PROGRESS,
    COMPLETED,
    ALL,
    NEEDS_REVIEW,
    FAVORITES
}
