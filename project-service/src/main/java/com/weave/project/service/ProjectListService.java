package com.weave.project.service;

import com.weave.project.integration.ProjectChangeRequestGateway.ChangeRequestCount;
import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.project.integration.ProjectIdentityGateway.MemberSummary;
import com.weave.project.integration.ProjectIdentityGateway.ProjectRole;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.global.auth.CurrentMember;
import com.weave.global.response.PageRequests;
import com.weave.project.dto.CustomerListResponse;
import com.weave.project.dto.ProjectDetailResponse;
import com.weave.project.dto.ProjectListQuery;
import com.weave.project.dto.ProjectListResponse;
import com.weave.project.dto.ProjectListSummaryResponse;
import com.weave.project.dto.ProjectListTab;
import com.weave.project.dto.ProjectScope;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ProjectStatus;
import com.weave.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A. 프로젝트 홈 — 목록(A-02)·요약 카드(A-03)·고객사 필터·내보내기(A-05).
 *
 * <p>조회 범위 ALL은 같은 회사의 모든 프로젝트, MINE은 내가 프로젝트 멤버인 프로젝트다.
 * 상세(A-06)는 프로젝트 멤버만 열 수 있으므로 목록 각 줄에 myProjectRole을 함께 준다.
 * 한 회사의 프로젝트 수가 많지 않다고 보고, 회사 프로젝트를 읽은 뒤 필터·탭 건수·페이지는 메모리에서 계산한다.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectListService {

    private final ProjectRepository projectRepository;
    private final ObjectProvider<ProjectIdentityGateway> projectIdentityGatewayProvider;
    private final ProjectChangeRequestGateway projectChangeRequestGateway;

    /** A-02 프로젝트 목록 (회사 구성원) — 최근 등록순 */
    public ProjectListResponse list(CurrentMember member, ProjectListQuery query, int page, int size) {
        PageRequest pageable = PageRequests.of(page, size, Sort.unsorted());
        Scoped scoped = load(member, query);
        List<Project> filtered = scoped.projects().stream().filter(p -> matchesFilters(p, query)).toList();
        ProjectListResponse.TabCounts tabCounts = new ProjectListResponse.TabCounts(
                filtered.stream().filter(Project::isOngoing).count(),
                filtered.stream().filter(p -> p.getProjectStatus() == ProjectStatus.COMPLETED).count(),
                filtered.size());
        List<Project> tabbed = filtered.stream().filter(p -> matchesTab(p, query.tab())).toList();
        int from = (int) Math.min(pageable.getOffset(), tabbed.size());
        int to = Math.min(from + size, tabbed.size());
        List<Project> pageItems = tabbed.subList(from, to);
        int totalPages = tabbed.isEmpty() ? 0 : (tabbed.size() + size - 1) / size;
        return new ProjectListResponse(tabCounts, toItems(pageItems, scoped.myProjectIds(), member), page, size,
                tabbed.size(), totalPages);
    }

    /** A-03 목록 상단 요약 카드 — 조회 범위만 적용 (탭·필터와 무관) */
    public ProjectListSummaryResponse summary(CurrentMember member, ProjectScope scope) {
        List<Project> projects = load(member, new ProjectListQuery(scope, null, null, null, null)).projects();
        Map<UUID, ChangeRequestCount> counts = countChangeRequests(projects);
        long openCount = counts.values().stream().mapToLong(ChangeRequestCount::openCount).sum();
        long openProjects = counts.values().stream().filter(c -> c.openCount() > 0).count();
        // TODO(B·C 연결): 확인 필요(AI 검토·승인) — B 요약 메서드에 상태별 건수가 생기면 연결
        // TODO(E 연결): 고객 협의 중(답변 대기)
        return new ProjectListSummaryResponse(
                new ProjectListSummaryResponse.NeedsReview(null, null, null),
                new ProjectListSummaryResponse.InProgress(openCount, openProjects),
                new ProjectListSummaryResponse.Negotiating(null, null),
                List.of()); // TODO(F 연결): 모놀리스 #92(미청구 합산) 미반영. 청구(billing-service) 연결 방식이 정해진 뒤 반영
    }

    /** 고객사 필터 목록 — 조회 범위 안 프로젝트의 고객사 */
    public CustomerListResponse customers(CurrentMember member, ProjectScope scope) {
        Map<String, Long> counts = new TreeMap<>();
        load(member, new ProjectListQuery(scope, null, null, null, null)).projects()
                .forEach(p -> counts.merge(p.getCustomerName(), 1L, Long::sum));
        return new CustomerListResponse(counts.entrySet().stream()
                .map(e -> new CustomerListResponse.Customer(e.getKey(), e.getValue())).toList());
    }

    /** A-05 프로젝트 목록 내보내기 — 목록과 같은 조건(탭 포함), 페이지 없이 전체. 엑셀에서 열리도록 UTF-8 BOM CSV */
    public byte[] export(CurrentMember member, ProjectListQuery query) {
        Scoped scoped = load(member, query);
        List<Project> rows = scoped.projects().stream()
                .filter(p -> matchesFilters(p, query) && matchesTab(p, query.tab())).toList();
        List<ProjectListResponse.Item> items = toItems(rows, scoped.myProjectIds(), member);
        StringBuilder csv = new StringBuilder("﻿");
        csv.append("프로젝트명,고객사,회사의 역할,담당 PM,계약 금액,통화,시작일,종료일,변경 요청 수,상태\r\n");
        for (ProjectListResponse.Item item : items) {
            csv.append(String.join(",", cell(item.projectName()), cell(item.customerName()),
                    cell(item.companyRoleName()), cell(item.pmName()),
                    cell(item.contractAmount() == null ? null : item.contractAmount().toPlainString()),
                    cell(item.projectCurrency()), cell(item.startDate()), cell(item.endDate()),
                    cell(String.valueOf(item.changeRequestCount())), cell(statusLabel(item.projectStatus()))))
                    .append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ===== 내부 =====

    private record Scoped(List<Project> projects, Set<UUID> myProjectIds) {
    }

    private Scoped load(CurrentMember member, ProjectListQuery query) {
        Set<UUID> mine = projectIdentityGateway().getProjectIdsOf(member.companyMemberId());
        List<Project> projects = projectRepository.findByCompanyIdOrderByCreatedAtDesc(member.companyId());
        if (query.scope() == ProjectScope.MINE) {
            projects = projects.stream().filter(p -> mine.contains(p.getProjectId())).toList();
        }
        return new Scoped(projects, mine);
    }

    private boolean matchesFilters(Project p, ProjectListQuery query) {
        if (query.customerName() != null && !query.customerName().equals(p.getCustomerName())) {
            return false;
        }
        if (query.period() != null) {
            LocalDate monthStart = query.period().atDay(1);
            LocalDate monthEnd = query.period().atEndOfMonth();
            if (p.getStartDate() != null && p.getStartDate().isAfter(monthEnd)) return false;
            if (p.getEndDate() != null && p.getEndDate().isBefore(monthStart)) return false;
        }
        if (query.keyword() != null) {
            String keyword = query.keyword().toLowerCase(Locale.ROOT);
            String text = (p.getProjectName() + " " + p.getCustomerName()).toLowerCase(Locale.ROOT);
            return text.contains(keyword);
        }
        return true;
    }

    private boolean matchesTab(Project p, ProjectListTab tab) {
        return switch (tab) {
            case IN_PROGRESS -> p.isOngoing();
            case COMPLETED -> p.getProjectStatus() == ProjectStatus.COMPLETED;
            case ALL -> true;
        };
    }

    private List<ProjectListResponse.Item> toItems(List<Project> projects, Set<UUID> mine, CurrentMember member) {
        if (projects.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = projects.stream().map(Project::getProjectId).toList();
        Map<UUID, ChangeRequestCount> counts = countChangeRequests(projects);
        Map<UUID, List<MemberSummary>> managers = projectIdentityGateway().getProjectManagers(ids);
        return projects.stream().map(p -> {
            List<MemberSummary> pms = managers.getOrDefault(p.getProjectId(), List.of());
            String pmName = pms.stream().map(MemberSummary::memberName).filter(ProjectListService::hasText)
                    .collect(Collectors.joining(", "));
            ProjectRole myRole = !mine.contains(p.getProjectId()) ? null
                    : pms.stream().anyMatch(m -> m.companyMemberId().equals(member.companyMemberId()))
                    ? ProjectRole.PM : ProjectRole.MEMBER;
            ChangeRequestCount count = counts.getOrDefault(p.getProjectId(), new ChangeRequestCount(0, 0));
            // TODO(B 연결): 확인 필요 수 — B 요약 메서드에 상태별 건수가 생기면 연결
            // TODO(D·E 연결): 지연 예상 일수·누적 변경 영향
            return new ProjectListResponse.Item(p.getProjectId(), p.getProjectName(), p.getCustomerName(),
                    p.getCompanyRoleName(), pmName.isEmpty() ? null : pmName, p.getContractAmount(),
                    p.getProjectCurrency(), p.getStartDate(), p.getEndDate(), null, count.totalCount(), null,
                    ProjectDetailResponse.CumulativeImpact.notConnected(), p.getProjectStatus(), myRole);
        }).toList();
    }

    private Map<UUID, ChangeRequestCount> countChangeRequests(List<Project> projects) {
        if (projects.isEmpty()) {
            return Map.of();
        }
        return projectChangeRequestGateway.countChangeRequests(projects.stream().map(Project::getProjectId).toList());
    }

    private ProjectIdentityGateway projectIdentityGateway() {
        return projectIdentityGatewayProvider.getObject();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String statusLabel(ProjectStatus status) {
        return switch (status) {
            case PREPARING -> "준비 중";
            case IN_PROGRESS -> "진행 중";
            case COMPLETED -> "완료";
            case CANCELLED -> "취소";
        };
    }

    /** CSV 셀 — 쉼표·따옴표·줄바꿈이 있으면 따옴표로 감싼다. 수식 실행을 막으려고 =,+,-,@로 시작하면 '를 붙인다 */
    private static String cell(Object value) {
        if (value == null) {
            return "";
        }
        String text = value.toString();
        if (!text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            text = "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

}
