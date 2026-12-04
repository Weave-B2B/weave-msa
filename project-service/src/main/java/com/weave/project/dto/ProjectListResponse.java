package com.weave.project.dto;

import com.weave.project.integration.ProjectIdentityGateway.ProjectRole;
import com.weave.project.entity.enums.ProjectStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A-02 프로젝트 목록 — 탭별 건수 + 페이지 */
public record ProjectListResponse(
        TabCounts tabCounts,
        List<Item> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        ProjectHomeAttention attention
) {
    /** 진행 중(준비 중 포함) / 완료 / 전체 — 조회 범위·고객사·기간·검색을 적용한 건수 */
    public record TabCounts(long inProgress, long completed, long all, Long needsReview, long favorites) {
        public TabCounts(long inProgress, long completed, long all) {
            this(inProgress, completed, all, 0L, 0L);
        }
    }

    /**
     * 목록 한 줄. 화면 열: 프로젝트명·고객사 / 담당PM / 계약금액 / 기간(+지연 예상) / 변경 요청·확인 필요 / 누적 변경 영향 / 상태.
     * 다른 파트 숫자가 아직 연결되지 않은 값은 null이다.
     */
    public record Item(
            UUID projectId,
            String projectName,
            String customerName,
            String companyRoleName,
            /** 담당 PM 이름 (G 프로젝트 멤버 PM, 여러 명이면 쉼표로) */
            String pmName,
            BigDecimal contractAmount,
            String projectCurrency,
            LocalDate startDate,
            LocalDate endDate,
            /** 지연 예상 일수 (D·E 연결 전 null) */
            Integer expectedDelayDays,
            /** 변경 요청 수 (B) */
            long changeRequestCount,
            /** 확인 필요 수 (B 상태별 건수 연결 전 null) */
            Long needsReviewCount,
            ProjectDetailResponse.CumulativeImpact cumulativeImpact,
            ProjectStatus projectStatus,
            /** 내 프로젝트 역할. 멤버가 아니면 null (상세를 열 수 없음) */
            ProjectRole myProjectRole, com.weave.project.entity.enums.ContractType contractType, long openChangeRequestCount, ProjectDetailResponse.CurrentBaseline currentBaseline, boolean favorite, java.time.OffsetDateTime lastViewedAt
    ) {
    }
}
