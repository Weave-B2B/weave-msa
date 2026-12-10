package com.weave.integration.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.BusinessException;
import com.weave.integration.client.AdfText;
import com.weave.integration.client.JiraCloudClient;
import com.weave.integration.client.JiraCloudClient.JiraClientException;
import com.weave.integration.entity.ExternalOAuthConnection;
import com.weave.integration.entity.IntegrationConnectionStatus;
import com.weave.integration.entity.IntegrationProvider;
import com.weave.integration.entity.ProjectIntegrationMapping;
import com.weave.integration.exception.IntegrationErrorCode;
import com.weave.integration.repository.ProjectIntegrationMappingRepository;
import com.weave.run.integration.RunAuthorizationGateway;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * AI 서버 전용 내부 Jira 조회 서비스.
 * 실행 주체(actorMemberId)의 프로젝트 접근 권한과 본인 OAuth 매핑을 검증하고,
 * 매핑된 단일 Jira 프로젝트 키로만 JQL 및 API 조회를 제한한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JiraQueryService {

    private static final Pattern PROJECT_KEY_PATTERN = Pattern.compile("^[A-Z][A-Z0-9]{1,9}$");
    private static final Pattern ISSUE_KEY_PATTERN = Pattern.compile("^([A-Z][A-Z0-9]{1,9})-\\d+$");
    private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern JQL_SPECIAL_PATTERN = Pattern.compile("[+\\-&|!(){}\\[\\]^~*?\\\\:/\"']");
    private static final String DEFAULT_SPRINT_FIELD = "customfield_10020";
    private static final java.util.Set<String> START_FIELD_NAMES = java.util.Set.of("start date", "시작일", "시작 날짜", "시작 일자");
    private static final java.time.Duration START_FIELD_TTL = java.time.Duration.ofHours(1);
    private static final java.time.format.DateTimeFormatter JIRA_DATE_TIME = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXX");
    private static final java.time.ZoneId SEOUL = java.time.ZoneId.of("Asia/Seoul");
    private record CachedField(String id, java.time.Instant expiresAt) {}
    private final Map<String, CachedField> startFields = new java.util.concurrent.ConcurrentHashMap<>();

    private static final List<String> SUMMARY_FIELDS = List.of(
            "summary", "status", "issuetype", "assignee", "parent", "labels", "components", "updated");
    private static final List<String> DETAIL_FIELDS = List.of(
            "summary", "status", "issuetype", "assignee", "parent", "labels", "components", "updated",
            "description", "subtasks", "issuelinks", "timetracking", "comment", DEFAULT_SPRINT_FIELD);

    private static final Map<String, String> STATUS_CATEGORY_MAP = Map.of(
            "new", "todo",
            "indeterminate", "in_progress",
            "done", "done"
    );
    private static final Map<String, String> STATUS_JQL_MAP = Map.of(
            "todo", "To Do",
            "in_progress", "In Progress",
            "done", "Done"
    );

    private final ProjectIntegrationMappingRepository mappingRepository;
    private final JiraIntegrationService integrationService;
    private final JiraCloudClient jiraClient;
    private final RunAuthorizationGateway authorizationGateway;

    @Transactional(readOnly = true)
    public JiraScopeView getScope(UUID actorMemberId, UUID projectId) {
        authorizationGateway.assertProjectAccess(actorMemberId, projectId);
        Optional<ProjectIntegrationMapping> opt = resolveMapping(actorMemberId, projectId);
        if (opt.isEmpty()) {
            return new JiraScopeView(false, List.of(), null, "프로젝트에 연결된 Jira가 없습니다.");
        }
        ProjectIntegrationMapping mapping = opt.get();
        if (!mapping.isEnabled()) {
            return new JiraScopeView(false, List.of(), null, "프로젝트의 Jira 연동이 비활성화되어 있습니다.");
        }
        ExternalOAuthConnection conn = mapping.getConnection();
        if (conn == null || conn.getConnectionStatus() == IntegrationConnectionStatus.REVOKED) {
            return new JiraScopeView(false, List.of(), null, "Jira 계정 연결이 해제되어 있습니다.");
        }
        if (conn.getConnectionStatus() == IntegrationConnectionStatus.EXPIRED) {
            return new JiraScopeView(false, List.of(), null, "Jira 인증이 만료되었습니다. 다시 연결해 주세요.");
        }
        return new JiraScopeView(true, List.of(mapping.getExternalProjectKey()), mapping.getSiteUrl(), null);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public List<JiraIssueDto> searchIssues(UUID actorMemberId, UUID projectId, SearchRequest request) {
        ProjectIntegrationMapping mapping = requireActiveMapping(actorMemberId, projectId);
        String projectKey = validateProjectKey(mapping.getExternalProjectKey());
        String cleanQuery = cleanQuery(request.query());
        int limit = request.limit() == null ? 10 : Math.max(1, Math.min(request.limit(), 10));

        for (String field : List.of("summary", "text")) {
            String jql = buildSearchJql(projectKey, cleanQuery, request.statusCategory(), request.updatedSince(), field);
            List<JsonNode> raw = executeWithRefresh(mapping.getConnection().getConnectionId(),
                    token -> jiraClient.searchJql(token, mapping.getSiteId(), jql, SUMMARY_FIELDS, limit));
            if (!raw.isEmpty()) {
                return raw.stream().map(node -> toIssueDto(node, mapping.getSiteUrl(), false)).toList();
            }
        }
        return List.of();
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public JiraIssueDto getIssue(UUID actorMemberId, UUID projectId, String issueKey) {
        ProjectIntegrationMapping mapping = requireActiveMapping(actorMemberId, projectId);
        assertAllowedIssueKey(issueKey, mapping.getExternalProjectKey());

        JsonNode raw = executeWithRefresh(mapping.getConnection().getConnectionId(),
                token -> jiraClient.getIssue(token, mapping.getSiteId(), issueKey, DETAIL_FIELDS));
        return toIssueDto(raw, mapping.getSiteUrl(), true);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public EpicProgressDto getEpicProgress(UUID actorMemberId, UUID projectId, String epicKey) {
        ProjectIntegrationMapping mapping = requireActiveMapping(actorMemberId, projectId);
        assertAllowedIssueKey(epicKey, mapping.getExternalProjectKey());
        UUID connectionId = mapping.getConnection().getConnectionId();

        JsonNode epicRaw = executeWithRefresh(connectionId,
                token -> jiraClient.getIssue(token, mapping.getSiteId(), epicKey, List.of("summary", "status", "issuetype")));
        String title = epicRaw.path("fields").path("summary").asText("");

        String jql = "project = " + mapping.getExternalProjectKey() + " AND parent = " + epicKey;
        List<JsonNode> children = executeWithRefresh(connectionId,
                token -> jiraClient.searchJql(token, mapping.getSiteId(), jql, List.of("status", "timeestimate"), 50));

        Map<String, Integer> byStatus = new LinkedHashMap<>();
        double remainingSum = 0.0;
        boolean hasRemaining = false;
        List<String> childKeys = new ArrayList<>();

        for (JsonNode child : children) {
            childKeys.add(child.path("key").asText());
            JsonNode fields = child.path("fields");
            String catKey = fields.path("status").path("statusCategory").path("key").asText("");
            String mappedCat = STATUS_CATEGORY_MAP.getOrDefault(catKey, "unknown");
            byStatus.merge(mappedCat, 1, Integer::sum);

            JsonNode timeEst = fields.path("timeestimate");
            if (timeEst.isNumber()) {
                remainingSum += timeEst.asDouble() / 3600.0;
                hasRemaining = true;
            }
        }
        Collections.sort(childKeys);
        Double remainingHours = hasRemaining ? Math.round(remainingSum * 100.0) / 100.0 : null;
        return new EpicProgressDto(epicKey, title, byStatus, remainingHours, childKeys);
    }

    private static final int MAX_WORKLOG_RECORDS = 200;
    private static final int MAX_CHANGELOG_RECORDS = 200;
    private static final int MAX_RELATED_ISSUES = 20;
    private static final java.util.Set<String> TRACKED_CHANGELOG_FIELDS = java.util.Set.of(
            "status", "assignee", "timeoriginalestimate", "timeestimate", "duedate");

    @Transactional(noRollbackFor = BusinessException.class)
    public List<JiraWorklogDto> getWorklogs(UUID actorMemberId, UUID projectId, String issueKey) {
        ProjectIntegrationMapping mapping = requireActiveMapping(actorMemberId, projectId);
        assertAllowedIssueKey(issueKey, mapping.getExternalProjectKey());

        List<JiraWorklogDto> result = new ArrayList<>();
        int startAt = 0;
        int pageSize = 50;
        while (result.size() < MAX_WORKLOG_RECORDS) {
            int offset = startAt;
            JsonNode page = executeWithRefresh(mapping.getConnection().getConnectionId(),
                    token -> jiraClient.getIssueWorklogs(token, mapping.getSiteId(), issueKey, offset, pageSize));
            if (page == null || !page.path("worklogs").isArray()) break;
            JsonNode worklogs = page.get("worklogs");
            if (worklogs.isEmpty()) break;
            for (JsonNode w : worklogs) {
                long seconds = w.path("timeSpentSeconds").asLong(0);
                double hrs = Math.round((seconds / 3600.0) * 100.0) / 100.0;
                String comment = AdfText.toText(w.path("comment"));
                if (comment != null && comment.length() > 300) {
                    comment = comment.substring(0, 300) + "…";
                }
                result.add(new JiraWorklogDto(
                        issueKey,
                        textOrNull(w.path("id")),
                        textOrNull(w.path("author").path("displayName")),
                        textOrNull(w.path("started")),
                        seconds,
                        hrs,
                        textOrNull(w.path("created")),
                        textOrNull(w.path("updated")),
                        comment
                ));
                if (result.size() >= MAX_WORKLOG_RECORDS) break;
            }
            int total = page.path("total").asInt(0);
            startAt += worklogs.size();
            if (startAt >= total) break;
        }
        return result;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public List<JiraChangelogEntryDto> getChangelog(UUID actorMemberId, UUID projectId, String issueKey) {
        ProjectIntegrationMapping mapping = requireActiveMapping(actorMemberId, projectId);
        assertAllowedIssueKey(issueKey, mapping.getExternalProjectKey());

        List<JiraChangelogEntryDto> result = new ArrayList<>();
        int startAt = 0;
        int pageSize = 50;
        while (result.size() < MAX_CHANGELOG_RECORDS) {
            int offset = startAt;
            JsonNode page = executeWithRefresh(mapping.getConnection().getConnectionId(),
                    token -> jiraClient.getIssueChangelog(token, mapping.getSiteId(), issueKey, offset, pageSize));
            if (page == null || !page.path("values").isArray()) break;
            JsonNode histories = page.get("values");
            if (histories.isEmpty()) break;
            for (JsonNode h : histories) {
                String historyId = textOrNull(h.path("id"));
                String author = textOrNull(h.path("author").path("displayName"));
                String createdAt = textOrNull(h.path("created"));
                for (JsonNode item : h.path("items")) {
                    String field = textOrNull(item.path("field"));
                    if (field == null || !TRACKED_CHANGELOG_FIELDS.contains(field.toLowerCase(java.util.Locale.ROOT))) {
                        continue;
                    }
                    result.add(new JiraChangelogEntryDto(
                            issueKey,
                            historyId,
                            author,
                            createdAt,
                            field,
                            textOrNull(item.path("fromString")),
                            textOrNull(item.path("toString"))
                    ));
                    if (result.size() >= MAX_CHANGELOG_RECORDS) break;
                }
                if (result.size() >= MAX_CHANGELOG_RECORDS) break;
            }
            boolean isLast = page.path("isLast").asBoolean(true);
            int total = page.path("total").asInt(0);
            startAt += histories.size();
            if (isLast || (total > 0 && startAt >= total)) break;
        }
        return result;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public RelatedIssuesDto getRelatedIssues(UUID actorMemberId, UUID projectId, String issueKey) {
        ProjectIntegrationMapping mapping = requireActiveMapping(actorMemberId, projectId);
        String allowedProject = validateProjectKey(mapping.getExternalProjectKey());
        assertAllowedIssueKey(issueKey, allowedProject);

        JsonNode raw = executeWithRefresh(mapping.getConnection().getConnectionId(),
                token -> jiraClient.getIssue(token, mapping.getSiteId(), issueKey, DETAIL_FIELDS));
        JsonNode fields = raw.path("fields");

        java.util.Set<String> visited = new java.util.HashSet<>();
        visited.add(issueKey);
        List<String> keysToFetch = new ArrayList<>();
        Map<String, String> relationByKey = new LinkedHashMap<>();

        String parentKey = textOrNull(fields.path("parent").path("key"));
        if (parentKey != null && isAllowedKey(parentKey, allowedProject) && visited.add(parentKey)) {
            keysToFetch.add(parentKey);
            relationByKey.put(parentKey, "parent");
        }
        for (JsonNode sub : fields.path("subtasks")) {
            String subKey = textOrNull(sub.path("key"));
            if (subKey != null && isAllowedKey(subKey, allowedProject) && visited.add(subKey)
                    && keysToFetch.size() < MAX_RELATED_ISSUES) {
                keysToFetch.add(subKey);
                relationByKey.put(subKey, "subtask");
            }
        }
        for (JsonNode link : fields.path("issuelinks")) {
            String linkTypeName = textOrNull(link.path("type").path("name"));
            if (link.has("outwardIssue")) {
                String outKey = textOrNull(link.path("outwardIssue").path("key"));
                String rel = textOrNull(link.path("type").path("outward"));
                if (outKey != null && isAllowedKey(outKey, allowedProject) && visited.add(outKey)
                        && keysToFetch.size() < MAX_RELATED_ISSUES) {
                    keysToFetch.add(outKey);
                    relationByKey.put(outKey, rel != null ? rel : (linkTypeName != null ? linkTypeName : "related"));
                }
            }
            if (link.has("inwardIssue")) {
                String inKey = textOrNull(link.path("inwardIssue").path("key"));
                String rel = textOrNull(link.path("type").path("inward"));
                if (inKey != null && isAllowedKey(inKey, allowedProject) && visited.add(inKey)
                        && keysToFetch.size() < MAX_RELATED_ISSUES) {
                    keysToFetch.add(inKey);
                    relationByKey.put(inKey, rel != null ? rel : (linkTypeName != null ? linkTypeName : "related"));
                }
            }
        }

        if (keysToFetch.isEmpty()) {
            return new RelatedIssuesDto(issueKey, null, List.of(), List.of());
        }

        String jql = "project = " + allowedProject + " AND key in (" + String.join(", ", keysToFetch) + ")";
        List<JsonNode> fetched = executeWithRefresh(mapping.getConnection().getConnectionId(),
                token -> jiraClient.searchJql(token, mapping.getSiteId(), jql, SUMMARY_FIELDS, MAX_RELATED_ISSUES));

        Map<String, JiraIssueDto> byKey = new LinkedHashMap<>();
        for (JsonNode node : fetched) {
            JiraIssueDto dto = toIssueDto(node, mapping.getSiteUrl(), false);
            if (dto.key() != null) {
                byKey.put(dto.key(), dto);
            }
        }

        JiraIssueDto parent = parentKey != null ? byKey.get(parentKey) : null;
        List<JiraIssueDto> subtasks = new ArrayList<>();
        List<RelatedIssueLinkDto> links = new ArrayList<>();
        for (String k : keysToFetch) {
            JiraIssueDto dto = byKey.get(k);
            if (dto == null) continue;
            String rel = relationByKey.get(k);
            if ("parent".equals(rel)) continue;
            if ("subtask".equals(rel)) {
                subtasks.add(dto);
            } else {
                links.add(new RelatedIssueLinkDto(rel, dto));
            }
        }
        return new RelatedIssuesDto(issueKey, parent, subtasks, links);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public List<JiraIssueDto> filterIssues(UUID actorMemberId, UUID projectId, FilterSearchRequest request) {
        ProjectIntegrationMapping mapping = requireActiveMapping(actorMemberId, projectId);
        String projectKey = validateProjectKey(mapping.getExternalProjectKey());
        int limit = request.limit() == null ? 10 : Math.max(1, Math.min(request.limit(), 20));

        List<String> clauses = new ArrayList<>();
        clauses.add("project = " + projectKey);

        if (StringUtils.hasText(request.statusCategory())) {
            String mapped = STATUS_JQL_MAP.get(request.statusCategory());
            if (mapped == null) {
                throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "지원하지 않는 status_category입니다.");
            }
            clauses.add("statusCategory = \"" + mapped + "\"");
        }
        if (StringUtils.hasText(request.epicKey())) {
            assertAllowedIssueKey(request.epicKey(), projectKey);
            clauses.add("parent = " + request.epicKey());
        }
        if (StringUtils.hasText(request.component())) {
            String safeComp = sanitizeJqlLiteral(request.component());
            clauses.add("component = \"" + safeComp + "\"");
        }
        if (StringUtils.hasText(request.issueType())) {
            String safeType = sanitizeJqlLiteral(request.issueType());
            clauses.add("issuetype = \"" + safeType + "\"");
        }
        if (StringUtils.hasText(request.assignee())) {
            String safeAssignee = sanitizeJqlLiteral(request.assignee());
            clauses.add("assignee ~ \"" + safeAssignee + "\"");
        }
        if (StringUtils.hasText(request.updatedSince())) {
            if (!DATE_PATTERN.matcher(request.updatedSince()).matches()) {
                throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "updated_since는 YYYY-MM-DD 형식입니다.");
            }
            clauses.add("updated >= \"" + request.updatedSince() + "\"");
        }
        if (StringUtils.hasText(request.createdSince())) {
            if (!DATE_PATTERN.matcher(request.createdSince()).matches()) {
                throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "created_since는 YYYY-MM-DD 형식입니다.");
            }
            clauses.add("created >= \"" + request.createdSince() + "\"");
        }

        String jql = String.join(" AND ", clauses) + " ORDER BY updated DESC";
        List<JsonNode> raw = executeWithRefresh(mapping.getConnection().getConnectionId(),
                token -> jiraClient.searchJql(token, mapping.getSiteId(), jql, SUMMARY_FIELDS, limit));
        return raw.stream().map(node -> toIssueDto(node, mapping.getSiteUrl(), false)).toList();
    }

    private static boolean isAllowedKey(String issueKey, String allowedProjectKey) {
        Matcher m = ISSUE_KEY_PATTERN.matcher(issueKey == null ? "" : issueKey);
        return m.matches() && m.group(1).equals(allowedProjectKey);
    }

    private static String sanitizeJqlLiteral(String value) {
        String sanitized = JQL_SPECIAL_PATTERN.matcher(value.replaceAll("\\p{Cntrl}", " "))
                .replaceAll(" ").trim().replaceAll("\\s+", " ");
        if (sanitized.isEmpty()) {
            throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "유효하지 않은 필터 값입니다.");
        }
        return sanitized.length() > 100 ? sanitized.substring(0, 100) : sanitized;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public ProjectCatalogDto getCatalog(UUID actorMemberId, UUID projectId) {
        ProjectIntegrationMapping mapping = requireActiveMapping(actorMemberId, projectId);
        String projectKey = validateProjectKey(mapping.getExternalProjectKey());
        UUID connectionId = mapping.getConnection().getConnectionId();

        List<JsonNode> rawComponents = executeWithRefresh(connectionId,
                token -> jiraClient.getProjectComponents(token, mapping.getSiteId(), projectKey));
        List<String> components = new ArrayList<>();
        for (JsonNode c : rawComponents) {
            String name = c.path("name").asText("");
            if (StringUtils.hasText(name) && !components.contains(name)) {
                components.add(name);
            }
        }

        String jql = "project = " + projectKey + " AND issuetype = Epic AND statusCategory != Done ORDER BY updated DESC";
        List<JsonNode> rawEpics = executeWithRefresh(connectionId,
                token -> jiraClient.searchJql(token, mapping.getSiteId(), jql, SUMMARY_FIELDS, 20));
        List<JiraIssueDto> epics = rawEpics.stream()
                .map(node -> toIssueDto(node, mapping.getSiteUrl(), false))
                .toList();

        return new ProjectCatalogDto(components, epics);
    }

    /**
     * 프론트 업무 화면용. startDate·assigneeAvatarUrl은 Agent 조회 DTO(JiraIssueDto)에 넣지 않는다(ai-agent가 모르는 필드를 거부).
     * startDate는 Jira 시작일 필드, 비어 있으면 업무 생성일(서울 날짜)이다.
     */
    public record WorkItem(JiraIssueDto issue, String dueDate, String startDate, String assigneeAvatarUrl) {}
    public record WorkPage(JiraScopeView scope, List<WorkItem> items, String nextPageToken, java.time.Instant fetchedAt) {}

    @Transactional(noRollbackFor = BusinessException.class)
    public WorkPage listWork(UUID actor, UUID projectId, String query, String cursor) {
        JiraScopeView scope = getScope(actor, projectId);
        if (!scope.connected()) return new WorkPage(scope, List.of(), null, java.time.Instant.now());
        var mapping = requireActiveMapping(actor, projectId);
        String jql = "project = " + validateProjectKey(mapping.getExternalProjectKey());
        if (StringUtils.hasText(query)) {
            String original = cleanQuery(query);
            String clean = JQL_SPECIAL_PATTERN.matcher(original).replaceAll(" ").trim().replaceAll("\\s+", " ");
            if (clean.isBlank()) throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "검색할 업무 키나 제목을 입력해 주세요.");
            if (ISSUE_KEY_PATTERN.matcher(original).matches()) { assertAllowedIssueKey(original, mapping.getExternalProjectKey()); jql += " AND key = " + original; }
            else jql += " AND summary ~ \"" + clean + "\"";
        }
        final String search = jql + " ORDER BY updated DESC";
        var fields = new ArrayList<>(SUMMARY_FIELDS); fields.add("duedate"); fields.add("created");
        String startField = startDateField(mapping);
        if (startField != null) fields.add(startField);
        var page = executeWithRefresh(mapping.getConnection().getConnectionId(), token -> jiraClient.searchPage(token, mapping.getSiteId(), search, fields, cursor));
        page.issues().forEach(raw -> assertAllowedIssueKey(raw.path("key").asText(), mapping.getExternalProjectKey()));
        var items = page.issues().stream().map(raw -> new WorkItem(toIssueDto(raw, mapping.getSiteUrl(), false), textOrNull(raw.path("fields").path("duedate")), workStartDate(raw, startField), assigneeAvatarUrl(raw))).toList();
        return new WorkPage(scope, items, page.nextPageToken(), java.time.Instant.now());
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public WorkItem workDetail(UUID actor, UUID projectId, String key) {
        var mapping = requireActiveMapping(actor, projectId); assertAllowedIssueKey(key, mapping.getExternalProjectKey());
        var fields = new ArrayList<>(DETAIL_FIELDS); fields.add("duedate"); fields.add("created");
        String startField = startDateField(mapping);
        if (startField != null) fields.add(startField);
        var raw = executeWithRefresh(mapping.getConnection().getConnectionId(), token -> jiraClient.getIssue(token, mapping.getSiteId(), key, fields));
        return new WorkItem(toIssueDto(raw, mapping.getSiteUrl(), true), textOrNull(raw.path("fields").path("duedate")), workStartDate(raw, startField), assigneeAvatarUrl(raw));
    }

    private Optional<ProjectIntegrationMapping> resolveMapping(UUID actorMemberId, UUID projectId) {
        var personal = mappingRepository.findByProjectIdAndCompanyMemberIdAndProvider(
                projectId, actorMemberId, IntegrationProvider.JIRA);
        // Never replace an existing personal mapping, including expired/disabled ones.
        if (personal.isPresent()) return personal;
        return findSharedMapping(projectId);
    }

    private Optional<ProjectIntegrationMapping> findSharedMapping(UUID projectId) {
        return mappingRepository.findByProjectIdAndProviderAndSharedWithProjectTrue(projectId, IntegrationProvider.JIRA)
                .filter(ProjectIntegrationMapping::isSharedWithProject)
                .filter(ProjectIntegrationMapping::isEnabled)
                .filter(mapping -> mapping.getConnection().isActive())
                .filter(mapping -> {
                    try {
                        authorizationGateway.assertCanShareProjectIntegration(mapping.getCompanyMemberId(), projectId);
                        return true;
                    } catch (BusinessException denied) {
                        return false;
                    }
                });
    }

    /** Personal histories keep their original key. Shared histories are bound to the exact delegated connection and target. */
    @Transactional(readOnly = true)
    public String getHistoryScope(UUID actorMemberId, UUID projectId) {
        authorizationGateway.assertProjectAccess(actorMemberId, projectId);
        return resolveMapping(actorMemberId, projectId)
                .filter(ProjectIntegrationMapping::isEnabled)
                .filter(mapping -> mapping.getConnection().isActive())
                .map(mapping -> actorMemberId.equals(mapping.getCompanyMemberId())
                        ? mapping.getExternalProjectKey()
                        : "shared:" + mapping.getMappingId() + ":" + mapping.getConnection().getConnectionId()
                                + ":" + mapping.getSiteId() + ":" + mapping.getExternalProjectId())
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public Optional<com.weave.integration.dto.JiraIntegrationDtos.JiraMappingView> getSharedMapping(
            UUID actorMemberId, UUID projectId) {
        authorizationGateway.assertProjectAccess(actorMemberId, projectId);
        var personal = mappingRepository.findByProjectIdAndCompanyMemberIdAndProvider(
                projectId, actorMemberId, IntegrationProvider.JIRA);
        // Do not advertise a fallback that would bypass an existing inactive personal mapping.
        if (personal.isPresent() && (!personal.get().isEnabled() || !personal.get().getConnection().isActive())) {
            return Optional.empty();
        }
        return findSharedMapping(projectId).map(com.weave.integration.dto.JiraIntegrationDtos.JiraMappingView::from);
    }

    private ProjectIntegrationMapping requireActiveMapping(UUID actorMemberId, UUID projectId) {
        authorizationGateway.assertProjectAccess(actorMemberId, projectId);
        ProjectIntegrationMapping mapping = resolveMapping(actorMemberId, projectId)
                .filter(ProjectIntegrationMapping::isEnabled)
                .orElseThrow(() -> new BusinessException(IntegrationErrorCode.MAPPING_NOT_FOUND));
        if (!mapping.getConnection().isActive()) {
            throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }
        return mapping;
    }

    private <T> T executeWithRefresh(UUID connectionId, java.util.function.Function<String, T> call) {
        String accessToken = integrationService.getValidAccessTokenByConnectionId(connectionId, false);
        try {
            return call.apply(accessToken);
        } catch (JiraClientException e) {
            if (e.isAuthError()) {
                String refreshed = integrationService.getValidAccessTokenByConnectionId(connectionId, true);
                try {
                    return call.apply(refreshed);
                } catch (JiraClientException retryEx) {
                    if (retryEx.isAuthError()) {
                        throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
                    }
                    throw mapClientException(retryEx);
                }
            }
            throw mapClientException(e);
        }
    }

    private BusinessException mapClientException(JiraClientException e) {
        if (e.isNotFound()) {
            return new BusinessException(IntegrationErrorCode.MAPPING_NOT_FOUND, "Jira에서 대상을 찾지 못했습니다.");
        }
        return new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE, e.getMessage());
    }

    private static String validateProjectKey(String key) {
        if (!StringUtils.hasText(key) || !PROJECT_KEY_PATTERN.matcher(key).matches()) {
            throw new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED, "유효하지 않은 Jira 프로젝트 키입니다.");
        }
        return key;
    }

    private static void assertAllowedIssueKey(String issueKey, String allowedProjectKey) {
        Matcher m = ISSUE_KEY_PATTERN.matcher(issueKey == null ? "" : issueKey);
        if (!m.matches()) {
            throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "이슈 키 형식이 아닙니다: " + issueKey);
        }
        if (!m.group(1).equals(allowedProjectKey)) {
            throw new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED,
                    issueKey + "는 현재 프로젝트에 매핑된 Jira 프로젝트가 아닙니다.");
        }
    }

    private static String cleanQuery(String query) {
        if (!StringUtils.hasText(query)) {
            throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "검색어가 필요합니다.");
        }
        String sanitized = query.replaceAll("\\p{Cntrl}", " ").trim().replaceAll("\\s+", " ");
        if (sanitized.isEmpty()) {
            throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "검색어가 필요합니다.");
        }
        return sanitized.length() > 200 ? sanitized.substring(0, 200) : sanitized;
    }

    private static String buildSearchJql(String projectKey, String query, String statusCategory,
                                         String updatedSince, String field) {
        String escaped = JQL_SPECIAL_PATTERN.matcher(query).replaceAll(" ").trim().replaceAll("\\s+", " ");
        if (escaped.isEmpty()) {
            throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "검색어에 검색할 단어가 없습니다.");
        }
        List<String> clauses = new ArrayList<>();
        clauses.add("project = " + projectKey);
        clauses.add(field + " ~ \"" + escaped + "\"");
        if (StringUtils.hasText(statusCategory)) {
            String mapped = STATUS_JQL_MAP.get(statusCategory);
            if (mapped == null) {
                throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "지원하지 않는 status_category입니다.");
            }
            clauses.add("statusCategory = \"" + mapped + "\"");
        }
        if (StringUtils.hasText(updatedSince)) {
            if (!DATE_PATTERN.matcher(updatedSince).matches()) {
                throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "updated_since는 YYYY-MM-DD 형식입니다.");
            }
            clauses.add("updated >= \"" + updatedSince + "\"");
        }
        return String.join(" AND ", clauses) + " ORDER BY updated DESC";
    }

    private JiraIssueDto toIssueDto(JsonNode raw, String siteUrl, boolean detail) {
        String key = raw.path("key").asText("");
        JsonNode f = raw.path("fields");
        JsonNode statusNode = f.path("status");
        String statusCatKey = statusNode.path("statusCategory").path("key").asText("");
        String statusCat = STATUS_CATEGORY_MAP.getOrDefault(statusCatKey, "unknown");

        List<String> labels = new ArrayList<>();
        f.path("labels").forEach(l -> {
            if (l.isTextual()) {
                labels.add(l.asText());
            }
        });
        List<String> components = new ArrayList<>();
        f.path("components").forEach(c -> {
            String name = c.path("name").asText("");
            if (StringUtils.hasText(name)) {
                components.add(name);
            }
        });

        String assignee = textOrNull(f.path("assignee").path("displayName"));
        String parentKey = textOrNull(f.path("parent").path("key"));
        String issueType = textOrNull(f.path("issuetype").path("name"));
        String updatedAt = textOrNull(f.path("updated"));
        String url = StringUtils.hasText(siteUrl) ? siteUrl + "/browse/" + key : null;

        String description = null;
        Map<String, Integer> subtasksByStatus = Map.of();
        List<String> linkedKeys = List.of();
        String sprint = null;
        String sprintState = null;
        Double origHours = null;
        Double remHours = null;
        Double spentHours = null;
        List<String> recentComments = List.of();

        if (detail) {
            String desc = AdfText.toText(f.path("description")).trim();
            description = desc.isEmpty() ? null : desc;

            Map<String, Integer> subMap = new LinkedHashMap<>();
            for (JsonNode sub : f.path("subtasks")) {
                String subCat = sub.path("fields").path("status").path("statusCategory").path("key").asText("");
                subMap.merge(STATUS_CATEGORY_MAP.getOrDefault(subCat, "unknown"), 1, Integer::sum);
            }
            subtasksByStatus = subMap;

            List<String> links = new ArrayList<>();
            for (JsonNode l : f.path("issuelinks")) {
                String k = textOrNull(l.path("outwardIssue").path("key"));
                if (k == null) {
                    k = textOrNull(l.path("inwardIssue").path("key"));
                }
                if (k != null) {
                    links.add(k);
                }
            }
            linkedKeys = links;

            JsonNode sprints = f.path(DEFAULT_SPRINT_FIELD);
            if (sprints.isArray() && !sprints.isEmpty()) {
                JsonNode lastSprint = sprints.get(sprints.size() - 1);
                sprint = textOrNull(lastSprint.path("name"));
                sprintState = textOrNull(lastSprint.path("state"));
            }

            JsonNode tracking = f.path("timetracking");
            origHours = hours(tracking.path("originalEstimateSeconds"));
            remHours = hours(tracking.path("remainingEstimateSeconds"));
            spentHours = hours(tracking.path("timeSpentSeconds"));

            JsonNode commentsNode = f.path("comment").path("comments");
            if (commentsNode.isArray()) {
                int start = Math.max(0, commentsNode.size() - 3);
                List<String> cmts = new ArrayList<>();
                for (int i = start; i < commentsNode.size(); i++) {
                    String body = AdfText.toText(commentsNode.get(i).path("body")).trim();
                    if (!body.isEmpty()) {
                        cmts.add(body);
                    }
                }
                recentComments = cmts;
            }
        }

        return new JiraIssueDto(
                key,
                f.path("summary").asText(""),
                issueType,
                statusNode.path("name").asText(""),
                statusCat,
                assignee,
                parentKey,
                labels,
                components,
                updatedAt,
                url,
                description,
                subtasksByStatus,
                linkedKeys,
                sprint,
                sprintState,
                origHours,
                remHours,
                spentHours,
                recentComments
        );
    }

    /** 사이트별 시작일 필드 ID. 찾지 못하면 null(생성일로 대신한다). 필드 목록 조회는 사이트마다 1시간 캐시 */
    private String startDateField(ProjectIntegrationMapping mapping) {
        String site = mapping.getSiteId();
        CachedField cached = startFields.get(site);
        if (cached != null && cached.expiresAt().isAfter(java.time.Instant.now())) return cached.id();
        String id = null;
        java.time.Duration ttl = START_FIELD_TTL;
        try {
            id = findStartDateField(executeWithRefresh(mapping.getConnection().getConnectionId(), token -> jiraClient.getFields(token, site)));
        } catch (RuntimeException e) {
            // 필드 목록을 못 읽어도 업무 조회는 계속한다(생성일 사용). 짧게 캐시해 매 요청 재시도를 막는다
            log.warn("Jira 시작일 필드 조회 실패 site={}: {}", site, e.getMessage());
            ttl = java.time.Duration.ofMinutes(5);
        }
        startFields.put(site, new CachedField(id, java.time.Instant.now().plus(ttl)));
        return id;
    }

    /** 이름이 시작일인 날짜 필드(Jira Software 기본 'Start date' 등) */
    public static String findStartDateField(List<JsonNode> fields) {
        if (fields == null) return null;
        for (JsonNode field : fields) {
            String name = field.path("name").asText("").strip().toLowerCase(java.util.Locale.ROOT);
            if ("date".equals(field.path("schema").path("type").asText()) && START_FIELD_NAMES.contains(name)) {
                return textOrNull(field.path("id"));
            }
        }
        return null;
    }

    /** 업무 시작일: 시작일 필드(yyyy-MM-dd), 없으면 생성 시각의 서울 날짜 */
    public static String workStartDate(JsonNode raw, String startField) {
        JsonNode f = raw.path("fields");
        String start = startField == null ? null : textOrNull(f.path(startField));
        if (start != null && DATE_PATTERN.matcher(start).matches()) return start;
        String created = textOrNull(f.path("created"));
        if (created == null) return null;
        try {
            return java.time.OffsetDateTime.parse(created, JIRA_DATE_TIME).atZoneSameInstant(SEOUL).toLocalDate().toString();
        } catch (java.time.format.DateTimeParseException e) {
            return created.length() >= 10 && DATE_PATTERN.matcher(created.substring(0, 10)).matches() ? created.substring(0, 10) : null;
        }
    }

    /** 담당자 프로필 사진 주소(48px, 없으면 32px). https 주소만 돌려준다 */
    public static String assigneeAvatarUrl(JsonNode raw) {
        JsonNode urls = raw.path("fields").path("assignee").path("avatarUrls");
        for (String size : List.of("48x48", "32x32")) {
            String url = textOrNull(urls.path(size));
            if (url != null && url.startsWith("https://")) {
                return url;
            }
        }
        return null;
    }

    private static String textOrNull(JsonNode node) {
        return node.isTextual() && !node.asText().isBlank() ? node.asText() : null;
    }

    private static Double hours(JsonNode secondsNode) {
        if (!secondsNode.isNumber() || secondsNode.asDouble() < 0) {
            return null;
        }
        return Math.round((secondsNode.asDouble() / 3600.0) * 100.0) / 100.0;
    }

    public record SearchRequest(
            String query,
            @JsonProperty("status_category") String statusCategory,
            @JsonProperty("updated_since") String updatedSince,
            Integer limit
    ) {}

    public record JiraScopeView(
            boolean connected,
            @JsonProperty("jira_projects") List<String> jiraProjects,
            @JsonProperty("site_url") String siteUrl,
            String reason
    ) {}

    public record JiraIssueDto(
            String key,
            String title,
            @JsonProperty("issue_type") String issueType,
            String status,
            @JsonProperty("status_category") String statusCategory,
            String assignee,
            @JsonProperty("parent_key") String parentKey,
            List<String> labels,
            List<String> components,
            @JsonProperty("updated_at") String updatedAt,
            String url,
            String description,
            @JsonProperty("subtasks_by_status") Map<String, Integer> subtasksByStatus,
            @JsonProperty("linked_keys") List<String> linkedKeys,
            String sprint,
            @JsonProperty("sprint_state") String sprintState,
            @JsonProperty("original_estimate_hours") Double originalEstimateHours,
            @JsonProperty("remaining_estimate_hours") Double remainingEstimateHours,
            @JsonProperty("time_spent_hours") Double timeSpentHours,
            @JsonProperty("recent_comments") List<String> recentComments
    ) {}

    public record EpicProgressDto(
            @JsonProperty("epic_key") String epicKey,
            String title,
            @JsonProperty("children_by_status") Map<String, Integer> childrenByStatus,
            @JsonProperty("remaining_estimate_hours") Double remainingEstimateHours,
            @JsonProperty("child_keys") List<String> childKeys
    ) {}

    public record ProjectCatalogDto(
            List<String> components,
            List<JiraIssueDto> epics
    ) {}

    public record FilterSearchRequest(
            String assignee,
            @JsonProperty("status_category") String statusCategory,
            @JsonProperty("epic_key") String epicKey,
            String component,
            @JsonProperty("issue_type") String issueType,
            @JsonProperty("updated_since") String updatedSince,
            @JsonProperty("created_since") String createdSince,
            Integer limit
    ) {}

    public record JiraWorklogDto(
            @JsonProperty("issue_key") String issueKey,
            @JsonProperty("worklog_id") String worklogId,
            String author,
            @JsonProperty("started_at") String startedAt,
            @JsonProperty("time_spent_seconds") long timeSpentSeconds,
            @JsonProperty("time_spent_hours") double timeSpentHours,
            @JsonProperty("created_at") String createdAt,
            @JsonProperty("updated_at") String updatedAt,
            String comment
    ) {}

    public record JiraChangelogEntryDto(
            @JsonProperty("issue_key") String issueKey,
            @JsonProperty("history_id") String historyId,
            String author,
            @JsonProperty("created_at") String createdAt,
            String field,
            @JsonProperty("from_value") String fromValue,
            @JsonProperty("to_value") String toValue
    ) {}

    public record RelatedIssueLinkDto(
            @JsonProperty("relation_type") String relationType,
            JiraIssueDto issue
    ) {}

    public record RelatedIssuesDto(
            @JsonProperty("source_issue_key") String sourceIssueKey,
            JiraIssueDto parent,
            List<JiraIssueDto> subtasks,
            List<RelatedIssueLinkDto> links
    ) {}
}
