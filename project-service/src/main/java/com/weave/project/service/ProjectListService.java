package com.weave.project.service;

import com.weave.project.integration.ProjectChangeRequestGateway.ChangeRequestCount;
import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.project.integration.ProjectIdentityGateway.MemberSummary;
import com.weave.project.integration.ProjectIdentityGateway.ProjectRole;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.project.integration.ProjectBillingGateway;
import com.weave.global.auth.CurrentMember;
import com.weave.global.response.PageRequests;
import com.weave.project.dto.CustomerListResponse;
import com.weave.project.dto.ProjectDetailResponse;
import com.weave.project.dto.ProjectListQuery;
import com.weave.project.dto.ProjectListResponse;
import com.weave.project.dto.ProjectListSummaryResponse;
import com.weave.project.dto.ProjectListTab;
import com.weave.project.dto.ProjectScope;
import com.weave.project.dto.ProjectHomeAttention;
import com.weave.project.dto.ProjectListSort;
import com.weave.project.entity.ProjectMemberPreference;
import com.weave.project.repository.ProjectMemberPreferenceRepository;
import com.weave.project.integration.ProjectAttentionGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.Comparator;
import java.time.OffsetDateTime;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ProjectStatus;
import com.weave.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final com.weave.project.repository.BaselineRepository baselineRepository;
    private final ObjectProvider<ProjectIdentityGateway> projectIdentityGatewayProvider;
    private final ProjectChangeRequestGateway projectChangeRequestGateway;
    private final ProjectBillingGateway projectBillingGateway;
    private final ProjectMemberPreferenceRepository preferenceRepository;
    private final ProjectAttentionGateway attentionGateway;
    private final PlatformTransactionManager transactionManager;

    /** A-02 프로젝트 목록 (회사 구성원) — 최근 등록순 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ProjectListResponse list(CurrentMember member, ProjectListQuery query, int page, int size) {
        PageRequest pageable = PageRequests.of(page, size, Sort.unsorted());
        Scoped scoped = load(member, query);
        Map<UUID, PreferenceData> preferences = preferences(scoped.projects(), member);
        ProjectHomeAttention attention = attention(scoped, member);
        if (query.tab() == ProjectListTab.NEEDS_REVIEW && !attention.available()) {
            throw new BusinessException(GlobalErrorCode.SERVICE_UNAVAILABLE,
                    "확인 필요 현황을 불러오지 못했습니다. 다시 시도해 주세요.");
        }
        List<ProjectData> filtered = scoped.projects().stream().filter(p -> matchesFilters(p, query)).toList();
        var reviewCounts = reviewCounts(attention);
        ProjectListResponse.TabCounts tabCounts = new ProjectListResponse.TabCounts(
                filtered.stream().filter(ProjectData::isOngoing).count(),
                filtered.stream().filter(p -> p.getProjectStatus() == ProjectStatus.COMPLETED).count(),
                filtered.size(), attention.available()
                        ? filtered.stream().filter(p -> reviewCounts.getOrDefault(p.getProjectId(), 0L) > 0).count() : null,
                filtered.stream().filter(p -> favorite(p, preferences)).count());
        List<ProjectData> tabbed = filtered.stream()
                .filter(p -> matchesTab(p, query.tab(), preferences, reviewCounts))
                .sorted(order(query.sort(), preferences)).toList();
        int from = (int) Math.min(pageable.getOffset(), tabbed.size());
        int to = Math.min(from + size, tabbed.size());
        List<ProjectData> pageItems = tabbed.subList(from, to);
        int totalPages = tabbed.isEmpty() ? 0 : (tabbed.size() + size - 1) / size;
        return new ProjectListResponse(tabCounts,
                toItems(pageItems, scoped.myProjectIds(), member, preferences, attention), page, size,
                tabbed.size(), totalPages, attention);
    }

    /** A-03 목록 상단 요약 카드 — 조회 범위만 적용 (탭·필터와 무관) */
    public ProjectListSummaryResponse summary(CurrentMember member, ProjectScope scope) {
        List<ProjectData> projects = load(member, new ProjectListQuery(scope, null, null, null, null)).projects();
        Map<UUID, ChangeRequestCount> counts = countChangeRequests(projects);
        long openCount = counts.values().stream().mapToLong(ChangeRequestCount::openCount).sum();
        long openProjects = counts.values().stream().filter(c -> c.openCount() > 0).count();
        // TODO(B·C 연결): 확인 필요(AI 검토·승인) — B 요약 메서드에 상태별 건수가 생기면 연결
        // TODO(E 연결): 고객 협의 중(답변 대기)
        return new ProjectListSummaryResponse(
                new ProjectListSummaryResponse.NeedsReview(null, null, null),
                new ProjectListSummaryResponse.InProgress(openCount, openProjects),
                new ProjectListSummaryResponse.Negotiating(null, null),
                unbilled(projects));
    }

    /** F 연결: 프로젝트별 미청구를 통화별로 합산한다. 후보가 없으면 빈 목록 */
    private List<ProjectListSummaryResponse.Unbilled> unbilled(List<ProjectData> projects) {
        if (projects.isEmpty()) {
            return List.of();
        }
        // 프로젝트마다 facade를 부르지 않고 한 번에 넘긴다 (후보 조회가 프로젝트 수만큼 늘지 않게)
        Map<UUID, List<ProjectBillingGateway.UnbilledSummary>> byProject = projectBillingGateway.getProjectUnbilledSummaries(
                projects.stream().map(ProjectData::getProjectId).toList());
        Map<String, ProjectListSummaryResponse.Unbilled> byCurrency = new TreeMap<>();
        for (List<ProjectBillingGateway.UnbilledSummary> summaries : byProject.values()) {
            for (ProjectBillingGateway.UnbilledSummary summary : summaries) {
                byCurrency.merge(summary.currency(),
                        new ProjectListSummaryResponse.Unbilled(
                                summary.currency(), summary.amount(), summary.billableCount()),
                        ProjectListService::sumUnbilled);
            }
        }
        return List.copyOf(byCurrency.values());
    }

    private static ProjectListSummaryResponse.Unbilled sumUnbilled(
            ProjectListSummaryResponse.Unbilled left, ProjectListSummaryResponse.Unbilled right) {
        return new ProjectListSummaryResponse.Unbilled(left.currency(),
                left.amount().add(right.amount()), left.billableCount() + right.billableCount());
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
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public byte[] export(CurrentMember member, ProjectListQuery query) {
        Scoped scoped = load(member, query);
        var preferences = preferences(scoped.projects(), member);
        var attention = attention(scoped, member);
        if (query.tab() == ProjectListTab.NEEDS_REVIEW && !attention.available()) {
            throw new BusinessException(GlobalErrorCode.SERVICE_UNAVAILABLE);
        }
        var reviewCounts = reviewCounts(attention);
        List<ProjectData> rows = scoped.projects().stream()
                .filter(p -> matchesFilters(p, query) && matchesTab(p, query.tab(), preferences, reviewCounts))
                .sorted(order(query.sort(), preferences)).toList();
        List<ProjectListResponse.Item> items = toItems(rows, scoped.myProjectIds(), member, preferences, attention);
        StringBuilder csv = new StringBuilder("");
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

    private <T> T readDatabase(java.util.function.Supplier<T> query) {
        var read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        // 프로젝트·즐겨찾기·기준선의 지연 필드까지 여기서 값으로 바꾸고 HTTP 대기 전에 연결을 반환한다.
        return read.execute(status -> query.get());
    }

    @lombok.Value
    private static class ProjectData {
        UUID projectId;
        String projectName;
        String customerName;
        String companyRoleName;
        java.math.BigDecimal contractAmount;
        String projectCurrency;
        LocalDate startDate;
        LocalDate endDate;
        OffsetDateTime createdAt;
        ProjectStatus projectStatus;
        com.weave.project.entity.enums.ContractType contractType;
        boolean ongoing;

        static ProjectData from(Project p) {
            return new ProjectData(p.getProjectId(), p.getProjectName(), p.getCustomerName(), p.getCompanyRoleName(),
                    p.getContractAmount(), p.getProjectCurrency(), p.getStartDate(), p.getEndDate(), p.getCreatedAt(),
                    p.getProjectStatus(), p.getContractType(), p.isOngoing());
        }
    }

    @lombok.Value
    private static class PreferenceData {
        boolean favorite;
        OffsetDateTime lastViewedAt;
    }

    private record Scoped(List<ProjectData> projects, Set<UUID> myProjectIds) {
    }

    private Scoped load(CurrentMember member, ProjectListQuery query) {
        Set<UUID> mine = projectIdentityGateway().getProjectIdsOf(member.companyMemberId());
        List<ProjectData> projects = readDatabase(() -> projectRepository.findByCompanyIdOrderByCreatedAtDesc(member.companyId())
                .stream().map(ProjectData::from).toList());
        if (query.scope() == ProjectScope.MINE) {
            projects = projects.stream().filter(p -> mine.contains(p.getProjectId())).toList();
        }
        return new Scoped(projects, mine);
    }

    private boolean matchesFilters(ProjectData p, ProjectListQuery query) {
        if (query.contractType() != null && query.contractType() != p.getContractType()) return false;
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

    private boolean matchesTab(ProjectData p, ProjectListTab tab, Map<UUID, PreferenceData> preferences,
                               Map<UUID, Long> reviewCounts) {
        return switch (tab) {
            case IN_PROGRESS -> p.isOngoing();
            case COMPLETED -> p.getProjectStatus() == ProjectStatus.COMPLETED;
            case ALL -> true;
            case FAVORITES -> favorite(p, preferences);
            case NEEDS_REVIEW -> reviewCounts.getOrDefault(p.getProjectId(), 0L) > 0;
        };
    }

    private List<ProjectListResponse.Item> toItems(List<ProjectData> projects, Set<UUID> mine, CurrentMember member,
            Map<UUID, PreferenceData> preferences, ProjectHomeAttention attention) {
        if (projects.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = projects.stream().map(ProjectData::getProjectId).toList();
        Map<UUID, ChangeRequestCount> counts = countChangeRequests(projects);
        Map<UUID, List<MemberSummary>> managers = projectIdentityGateway().getProjectManagers(ids);
        var baselines = readDatabase(() -> baselineRepository.findActiveForProjects(ids,
                com.weave.project.entity.enums.BaselineStatus.ACTIVE).stream().collect(Collectors.toMap(
                        b -> b.getProject().getProjectId(),
                        b -> new ProjectDetailResponse.CurrentBaseline(b.getBaselineId(), b.getBaselineVersionNo(), b.getBaselineEffectiveDate()),
                        (a, b) -> a.baselineVersionNo() >= b.baselineVersionNo() ? a : b)));
        var reviewCounts = reviewCounts(attention);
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
                    p.getProjectCurrency(), p.getStartDate(), p.getEndDate(), null, count.totalCount(),
                    attention.available() && mine.contains(p.getProjectId())
                            ? reviewCounts.getOrDefault(p.getProjectId(), 0L) : null,
                    ProjectDetailResponse.CumulativeImpact.notConnected(), p.getProjectStatus(), myRole, p.getContractType(), count.openCount(), baselines.get(p.getProjectId()), favorite(p, preferences),
                    preferences.containsKey(p.getProjectId()) ? preferences.get(p.getProjectId()).getLastViewedAt() : null);
        }).toList();
    }

    private Map<UUID, PreferenceData> preferences(List<ProjectData> projects, CurrentMember member) {
        if (projects.isEmpty()) return Map.of();
        return readDatabase(() -> preferenceRepository.findAllByCompanyMemberIdAndProject_ProjectIdIn(member.companyMemberId(),
                projects.stream().map(ProjectData::getProjectId).toList()).stream()
                .collect(Collectors.toMap(ProjectMemberPreference::getProjectId,
                        value -> new PreferenceData(value.isFavorite(), value.getLastViewedAt()))));
    }

    private ProjectHomeAttention attention(Scoped scoped, CurrentMember member) {
        List<UUID> accessible = scoped.projects().stream().map(ProjectData::getProjectId)
                .filter(scoped.myProjectIds()::contains).toList();
        if (accessible.isEmpty()) return ProjectHomeAttention.from(List.of());
        try {
            return ProjectHomeAttention.from(attentionGateway.read(accessible, member));
        } catch (BusinessException exception) {
            if (!exception.getErrorCode().getStatus().is5xxServerError()) throw exception;
            return ProjectHomeAttention.unavailable();
        }
    }

    private Map<UUID, Long> reviewCounts(ProjectHomeAttention attention) {
        return attention.requests().stream().filter(ProjectHomeAttention.Request::needsReview)
                .collect(Collectors.groupingBy(ProjectHomeAttention.Request::projectId, Collectors.counting()));
    }

    private boolean favorite(ProjectData project, Map<UUID, PreferenceData> preferences) {
        var preference = preferences.get(project.getProjectId());
        return preference != null && preference.isFavorite();
    }

    private Comparator<ProjectData> order(ProjectListSort sort, Map<UUID, PreferenceData> preferences) {
        Comparator<ProjectData> tieBreaker = Comparator.comparing(ProjectData::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ProjectData::getProjectId);
        if (sort == ProjectListSort.DEADLINE_ASC) {
            return Comparator.comparing(ProjectData::getEndDate, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(tieBreaker);
        }
        return Comparator.<ProjectData, OffsetDateTime>comparing(p -> {
                    var preference = preferences.get(p.getProjectId());
                    return preference == null ? null : preference.getLastViewedAt();
                }, Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(tieBreaker);
    }

    private Map<UUID, ChangeRequestCount> countChangeRequests(List<ProjectData> projects) {
        if (projects.isEmpty()) {
            return Map.of();
        }
        return projectChangeRequestGateway.countChangeRequests(projects.stream().map(ProjectData::getProjectId).toList());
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
