package com.weave.integration.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.BusinessException;
import com.weave.integration.client.GithubApiClient;
import com.weave.integration.client.GithubApiClient.GithubClientException;
import com.weave.integration.entity.ExternalOAuthConnection;
import com.weave.integration.entity.ProjectGithubRepositoryMapping;
import com.weave.integration.exception.IntegrationErrorCode;
import com.weave.integration.repository.ProjectGithubRepositoryMappingRepository;
import com.weave.run.integration.RunAuthorizationGateway;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * AI 서버가 호출하는 내부 GitHub 조회 서비스.
 * 모든 요청은 (actorMemberId, projectId) 접근 권한과 해당 프로젝트에 매핑된 GitHub 저장소 범위만 허용한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GithubQueryService {

    private static final int DEFAULT_PER_PAGE = 20;
    private static final int MAX_PER_PAGE = 50;
    private static final int MAX_REPOS_PER_SEARCH = 10;
    private static final Pattern PR_NUMBER_FROM_URL = Pattern.compile("/pulls/(\\d+)$");

    private final GithubApiClient githubClient;
    private final GithubIntegrationService integrationService;
    private final ProjectGithubRepositoryMappingRepository repoMappingRepository;
    private final RunAuthorizationGateway runAuthorizationGateway;
    private final Clock clock;

    @Transactional(readOnly = true)
    public GithubScopeView getScope(UUID actorMemberId, UUID projectId) {
        runAuthorizationGateway.assertProjectAccess(actorMemberId, projectId);
        List<ProjectGithubRepositoryMapping> mappings = repoMappingRepository
                .findByProjectIdAndCompanyMemberIdAndEnabledTrueOrderByFullNameAsc(projectId, actorMemberId);
        if (mappings.isEmpty()) {
            return new GithubScopeView(false, List.of(), "프로젝트에 연결된 GitHub 저장소가 없습니다.");
        }
        ExternalOAuthConnection conn = mappings.get(0).getConnection();
        if (conn == null || !conn.isActive()) {
            return new GithubScopeView(false, List.of(), "GitHub 계정 인증이 만료되었거나 해제되었습니다.");
        }
        List<GithubRepoRefDto> repos = mappings.stream().map(this::toRepoRef).toList();
        return new GithubScopeView(true, repos, null);
    }

    public List<GithubRepoRefDto> listRepositories(UUID actorMemberId, UUID projectId) {
        List<ProjectGithubRepositoryMapping> mappings = loadAllowedMappings(actorMemberId, projectId);
        return mappings.stream().map(this::toRepoRef).toList();
    }

    public GithubPullRequestSearchResult searchPullRequests(
            UUID actorMemberId,
            UUID projectId,
            SearchPullRequestsRequest request) {
        List<ProjectGithubRepositoryMapping> mappings = loadAllowedMappings(actorMemberId, projectId);
        List<ProjectGithubRepositoryMapping> targets = resolveTargetRepos(
                mappings,
                request != null ? request.repositoryId() : null,
                request != null ? request.repo() : null
        );
        if (targets.size() > MAX_REPOS_PER_SEARCH) {
            targets = targets.subList(0, MAX_REPOS_PER_SEARCH);
        }

        int page = request != null && request.page() != null ? Math.max(request.page(), 1) : 1;
        int perPage = request != null && request.perPage() != null
                ? Math.min(Math.max(request.perPage(), 1), MAX_PER_PAGE)
                : DEFAULT_PER_PAGE;
        String query = request != null ? cleanTerm(request.query()) : "";
        String issueKey = request != null ? cleanTerm(request.issueKey()) : "";
        String author = request != null ? cleanTerm(request.author()) : "";
        String state = request != null && StringUtils.hasText(request.state()) ? request.state().trim().toLowerCase() : "all";

        boolean useRepoListApi = !StringUtils.hasText(query)
                && !StringUtils.hasText(issueKey)
                && !StringUtils.hasText(author);

        UUID connectionId = mappings.get(0).getConnection().getConnectionId();
        String nowIso = OffsetDateTime.now(clock).toString();

        if (useRepoListApi) {
            String apiState = ("merged".equals(state) || "closed".equals(state)) ? "closed"
                    : ("open".equals(state) ? "open" : "all");
            int perRepoLimit = targets.size() == 1 ? perPage : Math.max(5, Math.min(perPage, 10));
            List<GithubPullRequestDto> items = new ArrayList<>();
            boolean hasNext = false;
            for (ProjectGithubRepositoryMapping repo : targets) {
                JsonNode arr = executeWithRefresh(connectionId, token ->
                        githubClient.listRepositoryPullRequests(token, repo.getOwner(), repo.getRepoName(), apiState, page, perRepoLimit));
                if (arr != null && arr.isArray()) {
                    if (arr.size() >= perRepoLimit) {
                        hasNext = true;
                    }
                    for (JsonNode n : arr) {
                        GithubPullRequestDto dto = parsePullRequest(repo, n);
                        if ("merged".equals(state) && !"merged".equals(dto.state())) {
                            continue;
                        }
                        if ("closed".equals(state) && "merged".equals(dto.state())) {
                            continue;
                        }
                        items.add(dto);
                    }
                }
            }
            items.sort((a, b) -> String.valueOf(b.updatedAt() != null ? b.updatedAt() : "")
                    .compareTo(String.valueOf(a.updatedAt() != null ? a.updatedAt() : "")));
            if (items.size() > perPage) {
                items = new ArrayList<>(items.subList(0, perPage));
                hasNext = true;
            }
            return new GithubPullRequestSearchResult(
                    items,
                    targets.stream().map(ProjectGithubRepositoryMapping::getFullName).toList(),
                    null,
                    items.size(),
                    hasNext,
                    false,
                    hasNext,
                    nowIso
            );
        }

        StringBuilder q = new StringBuilder("is:pr");
        for (ProjectGithubRepositoryMapping r : targets) {
            q.append(" repo:").append(r.getFullName());
        }
        if ("open".equals(state)) {
            q.append(" is:open");
        } else if ("merged".equals(state)) {
            q.append(" is:merged");
        } else if ("closed".equals(state)) {
            q.append(" is:closed is:unmerged");
        }
        if (StringUtils.hasText(author)) {
            q.append(" author:").append(author);
        }
        if (StringUtils.hasText(issueKey)) {
            q.append(" ").append(issueKey);
        }
        if (StringUtils.hasText(query)) {
            q.append(" ").append(query);
        }

        Map<String, ProjectGithubRepositoryMapping> byFullName = new LinkedHashMap<>();
        for (ProjectGithubRepositoryMapping r : targets) {
            byFullName.put(r.getFullName().toLowerCase(), r);
        }

        JsonNode root = executeWithRefresh(connectionId, token ->
                githubClient.searchPullRequests(token, q.toString(), page, perPage));
        int totalCount = root != null ? root.path("total_count").asInt(0) : 0;
        boolean incomplete = root != null && root.path("incomplete_results").asBoolean(false);
        JsonNode itemsNode = root != null ? root.get("items") : null;

        List<GithubPullRequestDto> items = new ArrayList<>();
        if (itemsNode != null && itemsNode.isArray()) {
            for (JsonNode n : itemsNode) {
                String repoFullName = extractRepoFullNameFromIssue(n);
                ProjectGithubRepositoryMapping repo = byFullName.get(repoFullName.toLowerCase());
                if (repo == null) {
                    continue;
                }
                items.add(parseSearchIssueAsPr(repo, n));
            }
        }
        boolean hasNext = (page * perPage) < totalCount;
        return new GithubPullRequestSearchResult(
                items,
                targets.stream().map(ProjectGithubRepositoryMapping::getFullName).toList(),
                totalCount,
                items.size(),
                hasNext,
                incomplete,
                incomplete || hasNext,
                nowIso
        );
    }

    public GithubPullRequestDto getPullRequest(
            UUID actorMemberId,
            UUID projectId,
            Long repositoryId,
            String repoFullName,
            int pullNumber) {
        List<ProjectGithubRepositoryMapping> mappings = loadAllowedMappings(actorMemberId, projectId);
        ProjectGithubRepositoryMapping repo = requireSingleTargetRepo(mappings, repositoryId, repoFullName);
        UUID connectionId = mappings.get(0).getConnection().getConnectionId();
        JsonNode n = executeWithRefresh(connectionId, token ->
                githubClient.getPullRequest(token, repo.getOwner(), repo.getRepoName(), pullNumber));
        return parsePullRequest(repo, n);
    }

    public GithubCommitListResult listPrCommits(
            UUID actorMemberId,
            UUID projectId,
            Long repositoryId,
            String repoFullName,
            int pullNumber,
            int page,
            int perPage) {
        List<ProjectGithubRepositoryMapping> mappings = loadAllowedMappings(actorMemberId, projectId);
        ProjectGithubRepositoryMapping repo = requireSingleTargetRepo(mappings, repositoryId, repoFullName);
        UUID connectionId = mappings.get(0).getConnection().getConnectionId();
        int safePage = Math.max(page, 1);
        int safePerPage = Math.min(Math.max(perPage, 1), MAX_PER_PAGE);
        JsonNode arr = executeWithRefresh(connectionId, token ->
                githubClient.listPullRequestCommits(token, repo.getOwner(), repo.getRepoName(), pullNumber, safePage, safePerPage));
        List<GithubCommitDto> commits = parseCommits(repo, arr);
        boolean hasNext = arr != null && arr.isArray() && arr.size() >= safePerPage;
        return new GithubCommitListResult(
                commits, repo.getFullName(), commits.size(), hasNext, false, OffsetDateTime.now(clock).toString());
    }

    public GithubChangedFileListResult listPrFiles(
            UUID actorMemberId,
            UUID projectId,
            Long repositoryId,
            String repoFullName,
            int pullNumber,
            int page,
            int perPage) {
        List<ProjectGithubRepositoryMapping> mappings = loadAllowedMappings(actorMemberId, projectId);
        ProjectGithubRepositoryMapping repo = requireSingleTargetRepo(mappings, repositoryId, repoFullName);
        UUID connectionId = mappings.get(0).getConnection().getConnectionId();
        int safePage = Math.max(page, 1);
        int safePerPage = Math.min(Math.max(perPage, 1), MAX_PER_PAGE);
        JsonNode arr = executeWithRefresh(connectionId, token ->
                githubClient.listPullRequestFiles(token, repo.getOwner(), repo.getRepoName(), pullNumber, safePage, safePerPage));
        List<GithubChangedFileDto> files = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                files.add(new GithubChangedFileDto(
                        n.path("filename").asText(""),
                        n.path("previous_filename").isNull() ? null : n.path("previous_filename").asText(null),
                        n.path("status").asText("modified"),
                        n.path("additions").asInt(0),
                        n.path("deletions").asInt(0)
                ));
            }
        }
        boolean hasNext = arr != null && arr.isArray() && arr.size() >= safePerPage;
        return new GithubChangedFileListResult(
                files, repo.getFullName(), pullNumber, files.size(), hasNext, OffsetDateTime.now(clock).toString());
    }

    public GithubReviewListResult listPrReviews(
            UUID actorMemberId,
            UUID projectId,
            Long repositoryId,
            String repoFullName,
            int pullNumber,
            int page,
            int perPage) {
        List<ProjectGithubRepositoryMapping> mappings = loadAllowedMappings(actorMemberId, projectId);
        ProjectGithubRepositoryMapping repo = requireSingleTargetRepo(mappings, repositoryId, repoFullName);
        UUID connectionId = mappings.get(0).getConnection().getConnectionId();
        int safePage = Math.max(page, 1);
        int safePerPage = Math.min(Math.max(perPage, 1), MAX_PER_PAGE);
        JsonNode arr = executeWithRefresh(connectionId, token ->
                githubClient.listPullRequestReviews(token, repo.getOwner(), repo.getRepoName(), pullNumber, safePage, safePerPage));
        List<GithubReviewDto> reviews = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                reviews.add(new GithubReviewDto(
                        n.path("id").asLong(0),
                        n.path("user").path("login").asText(""),
                        n.path("submitted_at").isNull() ? null : n.path("submitted_at").asText(null),
                        n.path("state").asText(""),
                        repo.getFullName() + "#" + pullNumber
                ));
            }
        }
        boolean hasNext = arr != null && arr.isArray() && arr.size() >= safePerPage;
        return new GithubReviewListResult(
                reviews, repo.getFullName(), pullNumber, reviews.size(), hasNext, OffsetDateTime.now(clock).toString());
    }

    public GithubCommitListResult listRepositoryCommits(
            UUID actorMemberId,
            UUID projectId,
            ListCommitsRequest request) {
        List<ProjectGithubRepositoryMapping> mappings = loadAllowedMappings(actorMemberId, projectId);
        ProjectGithubRepositoryMapping repo = requireSingleTargetRepo(
                mappings,
                request != null ? request.repositoryId() : null,
                request != null ? request.repo() : null
        );
        UUID connectionId = mappings.get(0).getConnection().getConnectionId();
        int page = request != null && request.page() != null ? Math.max(request.page(), 1) : 1;
        int perPage = request != null && request.perPage() != null
                ? Math.min(Math.max(request.perPage(), 1), MAX_PER_PAGE)
                : DEFAULT_PER_PAGE;
        String branch = request != null ? cleanTerm(request.branch()) : null;
        String author = request != null ? cleanTerm(request.author()) : null;
        String since = request != null ? cleanTerm(request.since()) : null;
        String until = request != null ? cleanTerm(request.until()) : null;

        JsonNode arr = executeWithRefresh(connectionId, token ->
                githubClient.listRepositoryCommits(
                        token, repo.getOwner(), repo.getRepoName(), branch, author, since, until, page, perPage));
        List<GithubCommitDto> commits = parseCommits(repo, arr);
        boolean hasNext = arr != null && arr.isArray() && arr.size() >= perPage;
        return new GithubCommitListResult(
                commits, repo.getFullName(), commits.size(), hasNext, false, OffsetDateTime.now(clock).toString());
    }

    public GithubCommitDto getCommit(
            UUID actorMemberId,
            UUID projectId,
            Long repositoryId,
            String repoFullName,
            String sha) {
        if (!StringUtils.hasText(sha) || !sha.matches("^[A-Fa-f0-9]{6,40}$")) {
            throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "올바르지 않은 Commit SHA 형식입니다.");
        }
        List<ProjectGithubRepositoryMapping> mappings = loadAllowedMappings(actorMemberId, projectId);
        ProjectGithubRepositoryMapping repo = requireSingleTargetRepo(mappings, repositoryId, repoFullName);
        UUID connectionId = mappings.get(0).getConnection().getConnectionId();
        JsonNode n = executeWithRefresh(connectionId, token ->
                githubClient.getCommit(token, repo.getOwner(), repo.getRepoName(), sha));
        return parseCommit(repo, n);
    }

    private List<ProjectGithubRepositoryMapping> loadAllowedMappings(UUID actorMemberId, UUID projectId) {
        runAuthorizationGateway.assertProjectAccess(actorMemberId, projectId);
        List<ProjectGithubRepositoryMapping> mappings = repoMappingRepository
                .findByProjectIdAndCompanyMemberIdAndEnabledTrueOrderByFullNameAsc(projectId, actorMemberId);
        if (mappings.isEmpty()) {
            throw new BusinessException(IntegrationErrorCode.MAPPING_NOT_FOUND,
                    "프로젝트에 연결된 GitHub 저장소가 없습니다.");
        }
        ExternalOAuthConnection conn = mappings.get(0).getConnection();
        if (conn == null || !conn.isActive()) {
            throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }
        return mappings;
    }

    private List<ProjectGithubRepositoryMapping> resolveTargetRepos(
            List<ProjectGithubRepositoryMapping> mappings,
            Long repositoryId,
            String repoFullName) {
        if (repositoryId == null && !StringUtils.hasText(repoFullName)) {
            return mappings;
        }
        return List.of(requireSingleTargetRepo(mappings, repositoryId, repoFullName));
    }

    private ProjectGithubRepositoryMapping requireSingleTargetRepo(
            List<ProjectGithubRepositoryMapping> mappings,
            Long repositoryId,
            String repoFullName) {
        if (repositoryId != null) {
            return mappings.stream()
                    .filter(m -> m.getGithubRepoId().equals(repositoryId))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED,
                            "현재 프로젝트에 매핑되지 않은 GitHub 저장소 ID입니다: " + repositoryId));
        }
        if (StringUtils.hasText(repoFullName)) {
            String target = repoFullName.trim();
            return mappings.stream()
                    .filter(m -> m.getFullName().equalsIgnoreCase(target))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED,
                            "현재 프로젝트에 매핑되지 않은 GitHub 저장소입니다: " + target));
        }
        if (mappings.size() == 1) {
            return mappings.get(0);
        }
        throw new BusinessException(IntegrationErrorCode.INVALID_INPUT,
                "복수 저장소가 연결된 프로젝트에서는 repositoryId 또는 repo를 지정해야 합니다.");
    }

    private <T> T executeWithRefresh(UUID connectionId, Function<String, T> call) {
        String token = integrationService.getValidAccessTokenByConnectionId(connectionId, false);
        try {
            return call.apply(token);
        } catch (GithubClientException e) {
            if (e.isUnauthorized()) {
                String refreshed = integrationService.getValidAccessTokenByConnectionId(connectionId, true);
                try {
                    return call.apply(refreshed);
                } catch (GithubClientException retryEx) {
                    throw mapGithubException(retryEx);
                }
            }
            throw mapGithubException(e);
        }
    }

    private BusinessException mapGithubException(GithubClientException e) {
        if (e.isUnauthorized()) {
            return new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }
        if (e.isNotFound()) {
            return new BusinessException(IntegrationErrorCode.INVALID_INPUT, "GitHub 리소스를 찾을 수 없습니다.");
        }
        if (e.isForbidden() && !e.isRateLimited()) {
            return new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED,
                    "GitHub 저장소 접근 권한이 없습니다.");
        }
        return new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE, e.getMessage());
    }

    private GithubRepoRefDto toRepoRef(ProjectGithubRepositoryMapping m) {
        return new GithubRepoRefDto(
                m.getGithubRepoId(),
                m.getOwner(),
                m.getRepoName(),
                m.getFullName(),
                m.getDefaultBranch(),
                m.getRepoUrl(),
                m.isPrivate()
        );
    }

    private GithubPullRequestDto parsePullRequest(ProjectGithubRepositoryMapping repo, JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE, "PR 응답이 비어 있습니다.");
        }
        boolean draft = n.path("draft").asBoolean(false);
        String rawState = n.path("state").asText("open");
        String mergedAt = n.path("merged_at").isNull() ? null : n.path("merged_at").asText(null);
        String state = normalizePrState(rawState, draft, mergedAt);

        List<String> labels = new ArrayList<>();
        if (n.has("labels") && n.get("labels").isArray()) {
            for (JsonNode lbl : n.get("labels")) {
                String name = lbl.path("name").asText("");
                if (!name.isEmpty()) {
                    labels.add(name);
                }
            }
        }
        return new GithubPullRequestDto(
                repo.getGithubRepoId(),
                repo.getFullName(),
                n.path("number").asInt(0),
                n.path("title").asText(""),
                truncate(n.path("body").isNull() ? null : n.path("body").asText(null), 2000),
                n.path("user").path("login").asText(""),
                state,
                draft,
                n.path("created_at").isNull() ? null : n.path("created_at").asText(null),
                n.path("updated_at").isNull() ? null : n.path("updated_at").asText(null),
                n.path("closed_at").isNull() ? null : n.path("closed_at").asText(null),
                mergedAt,
                n.path("head").path("ref").isNull() ? null : n.path("head").path("ref").asText(null),
                n.path("base").path("ref").isNull() ? null : n.path("base").path("ref").asText(null),
                labels,
                n.has("changed_files") ? n.path("changed_files").asInt(0) : null,
                n.has("additions") ? n.path("additions").asInt(0) : null,
                n.has("deletions") ? n.path("deletions").asInt(0) : null,
                n.path("html_url").asText("")
        );
    }

    private GithubPullRequestDto parseSearchIssueAsPr(ProjectGithubRepositoryMapping repo, JsonNode n) {
        boolean draft = n.path("draft").asBoolean(false);
        String rawState = n.path("state").asText("open");
        String mergedAt = n.path("pull_request").path("merged_at").isNull()
                ? null
                : n.path("pull_request").path("merged_at").asText(null);
        String state = normalizePrState(rawState, draft, mergedAt);

        List<String> labels = new ArrayList<>();
        if (n.has("labels") && n.get("labels").isArray()) {
            for (JsonNode lbl : n.get("labels")) {
                String name = lbl.path("name").asText("");
                if (!name.isEmpty()) {
                    labels.add(name);
                }
            }
        }
        return new GithubPullRequestDto(
                repo.getGithubRepoId(),
                repo.getFullName(),
                n.path("number").asInt(0),
                n.path("title").asText(""),
                truncate(n.path("body").isNull() ? null : n.path("body").asText(null), 2000),
                n.path("user").path("login").asText(""),
                state,
                draft,
                n.path("created_at").isNull() ? null : n.path("created_at").asText(null),
                n.path("updated_at").isNull() ? null : n.path("updated_at").asText(null),
                n.path("closed_at").isNull() ? null : n.path("closed_at").asText(null),
                mergedAt,
                null,
                null,
                labels,
                null,
                null,
                null,
                n.path("html_url").asText("")
        );
    }

    private String normalizePrState(String rawState, boolean draft, String mergedAt) {
        if (StringUtils.hasText(mergedAt)) {
            return "merged";
        }
        if ("closed".equalsIgnoreCase(rawState)) {
            return "closed";
        }
        if (draft) {
            return "draft";
        }
        return "open";
    }

    private String extractRepoFullNameFromIssue(JsonNode n) {
        String repoUrl = n.path("repository_url").asText("");
        int idx = repoUrl.indexOf("/repos/");
        if (idx >= 0) {
            return repoUrl.substring(idx + "/repos/".length());
        }
        String htmlUrl = n.path("html_url").asText("");
        Matcher m = PR_NUMBER_FROM_URL.matcher(htmlUrl);
        if (m.find()) {
            String prefix = htmlUrl.substring(0, m.start());
            int ghIdx = prefix.indexOf("github.com/");
            if (ghIdx >= 0) {
                return prefix.substring(ghIdx + "github.com/".length());
            }
        }
        return "";
    }

    private List<GithubCommitDto> parseCommits(ProjectGithubRepositoryMapping repo, JsonNode arr) {
        List<GithubCommitDto> out = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                out.add(parseCommit(repo, n));
            }
        }
        return out;
    }

    private GithubCommitDto parseCommit(ProjectGithubRepositoryMapping repo, JsonNode n) {
        JsonNode commit = n.path("commit");
        JsonNode authorNode = commit.path("author");
        JsonNode committerNode = commit.path("committer");
        String ghLogin = n.path("author").isObject() ? n.path("author").path("login").asText(null) : null;
        return new GithubCommitDto(
                repo.getGithubRepoId(),
                repo.getFullName(),
                n.path("sha").asText(""),
                truncate(commit.path("message").asText(""), 500),
                authorNode.path("name").asText(""),
                ghLogin,
                authorNode.path("date").isNull() ? null : authorNode.path("date").asText(null),
                committerNode.path("name").asText(null),
                committerNode.path("date").isNull() ? null : committerNode.path("date").asText(null),
                n.path("html_url").asText("")
        );
    }

    private String cleanTerm(String s) {
        if (!StringUtils.hasText(s)) {
            return "";
        }
        return s.replaceAll("[\\r\\n]+", " ").trim();
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    public record GithubScopeView(
            boolean connected,
            List<GithubRepoRefDto> repositories,
            String unavailableReason
    ) {
    }

    public record GithubRepoRefDto(
            long repositoryId,
            String owner,
            String name,
            String fullName,
            String defaultBranch,
            String url,
            boolean isPrivate
    ) {
    }

    public record SearchPullRequestsRequest(
            Long repositoryId,
            String repo,
            String query,
            String issueKey,
            String author,
            String state,
            Integer page,
            Integer perPage
    ) {
    }

    public record ListCommitsRequest(
            Long repositoryId,
            String repo,
            String branch,
            String author,
            String since,
            String until,
            Integer page,
            Integer perPage
    ) {
    }

    public record GithubPullRequestDto(
            long repositoryId,
            String repo,
            int number,
            String title,
            String body,
            String author,
            String state,
            boolean isDraft,
            String createdAt,
            String updatedAt,
            String closedAt,
            String mergedAt,
            String headBranch,
            String baseBranch,
            List<String> labels,
            Integer changedFileCount,
            Integer additions,
            Integer deletions,
            String url
    ) {
    }

    public record GithubPullRequestSearchResult(
            List<GithubPullRequestDto> items,
            List<String> searchedRepos,
            Integer totalCount,
            int returnedCount,
            boolean hasNextPage,
            boolean incompleteResults,
            boolean truncated,
            String fetchedAt
    ) {
    }

    public record GithubCommitDto(
            long repositoryId,
            String repo,
            String sha,
            String message,
            String author,
            String authorLogin,
            String authoredAt,
            String committer,
            String committedAt,
            String url
    ) {
    }

    public record GithubCommitListResult(
            List<GithubCommitDto> items,
            String repo,
            int returnedCount,
            boolean hasNextPage,
            boolean truncated,
            String fetchedAt
    ) {
    }

    public record GithubChangedFileDto(
            String filePath,
            String previousFilePath,
            String changeType,
            int additions,
            int deletions
    ) {
    }

    public record GithubChangedFileListResult(
            List<GithubChangedFileDto> items,
            String repo,
            int pullNumber,
            int returnedCount,
            boolean hasNextPage,
            String fetchedAt
    ) {
    }

    public record GithubReviewDto(
            long reviewId,
            String reviewer,
            String submittedAt,
            String reviewState,
            String prReference
    ) {
    }

    public record GithubReviewListResult(
            List<GithubReviewDto> items,
            String repo,
            int pullNumber,
            int returnedCount,
            boolean hasNextPage,
            String fetchedAt
    ) {
    }
}
