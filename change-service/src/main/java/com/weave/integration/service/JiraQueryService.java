package com.weave.integration.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.BusinessException;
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
        Optional<ProjectIntegrationMapping> opt = mappingRepository
                .findByProjectIdAndCompanyMemberIdAndProvider(projectId, actorMemberId, IntegrationProvider.JIRA);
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

    public record WorkItem(JiraIssueDto issue, String dueDate) {}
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
        var fields = new ArrayList<>(SUMMARY_FIELDS); fields.add("duedate");
        var page = executeWithRefresh(mapping.getConnection().getConnectionId(), token -> jiraClient.searchPage(token, mapping.getSiteId(), search, fields, cursor));
        page.issues().forEach(raw -> assertAllowedIssueKey(raw.path("key").asText(), mapping.getExternalProjectKey()));
        var items = page.issues().stream().map(raw -> new WorkItem(toIssueDto(raw, mapping.getSiteUrl(), false), textOrNull(raw.path("fields").path("duedate")))).toList();
        return new WorkPage(scope, items, page.nextPageToken(), java.time.Instant.now());
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public WorkItem workDetail(UUID actor, UUID projectId, String key) {
        var mapping = requireActiveMapping(actor, projectId); assertAllowedIssueKey(key, mapping.getExternalProjectKey());
        var fields = new ArrayList<>(DETAIL_FIELDS); fields.add("duedate");
        var raw = executeWithRefresh(mapping.getConnection().getConnectionId(), token -> jiraClient.getIssue(token, mapping.getSiteId(), key, fields));
        return new WorkItem(toIssueDto(raw, mapping.getSiteUrl(), true), textOrNull(raw.path("fields").path("duedate")));
    }

    private ProjectIntegrationMapping requireActiveMapping(UUID actorMemberId, UUID projectId) {
        authorizationGateway.assertProjectAccess(actorMemberId, projectId);
        ProjectIntegrationMapping mapping = mappingRepository
                .findByProjectIdAndCompanyMemberIdAndProvider(projectId, actorMemberId, IntegrationProvider.JIRA)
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
            String desc = adfToText(f.path("description")).trim();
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
                    String body = adfToText(commentsNode.get(i).path("body")).trim();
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

    private static String textOrNull(JsonNode node) {
        return node.isTextual() && !node.asText().isBlank() ? node.asText() : null;
    }

    private static Double hours(JsonNode secondsNode) {
        if (!secondsNode.isNumber() || secondsNode.asDouble() < 0) {
            return null;
        }
        return Math.round((secondsNode.asDouble() / 3600.0) * 100.0) / 100.0;
    }

    private static String adfToText(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode child : node) {
                sb.append(adfToText(child));
            }
            return sb.toString();
        }
        String type = node.path("type").asText("");
        String text = "text".equals(type) ? node.path("text").asText("") : adfToText(node.path("content"));
        if ("paragraph".equals(type) || "heading".equals(type) || "listItem".equals(type)) {
            return text + "\n";
        }
        return text;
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
}
