package com.weave.integration.controller;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.integration.service.GithubQueryService;
import com.weave.integration.service.GithubQueryService.GithubChangedFileListResult;
import com.weave.integration.service.GithubQueryService.GithubCommitDto;
import com.weave.integration.service.GithubQueryService.GithubCommitListResult;
import com.weave.integration.service.GithubQueryService.GithubPullRequestDto;
import com.weave.integration.service.GithubQueryService.GithubPullRequestSearchResult;
import com.weave.integration.service.GithubQueryService.GithubRepoRefDto;
import com.weave.integration.service.GithubQueryService.GithubReviewListResult;
import com.weave.integration.service.GithubQueryService.GithubScopeView;
import com.weave.integration.service.GithubQueryService.ListCommitsRequest;
import com.weave.integration.service.GithubQueryService.SearchPullRequestsRequest;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 서버 전용 내부 GitHub 조회 API.
 * X-Internal-Token은 InternalRunWebConfig의 인터셉터(/internal/**)가 검증한다.
 */
@RestController
@RequestMapping("/internal/v1/integrations/github/projects/{projectId}")
@RequiredArgsConstructor
public class InternalGithubIntegrationController {

    private static final String ACTOR_HEADER = "X-Actor-Member-Id";

    private final GithubQueryService queryService;

    @GetMapping("/scope")
    public GithubScopeView scope(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId) {
        return queryService.getScope(actor(actor), projectId);
    }

    @GetMapping("/repositories")
    public List<GithubRepoRefDto> repositories(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId) {
        return queryService.listRepositories(actor(actor), projectId);
    }

    @PostMapping("/pulls/search")
    public GithubPullRequestSearchResult searchPullRequests(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @RequestBody(required = false) SearchPullRequestsRequest request) {
        return queryService.searchPullRequests(actor(actor), projectId, request);
    }

    @GetMapping("/pulls/{pullNumber}")
    public GithubPullRequestDto getPullRequest(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable int pullNumber,
            @RequestParam(value = "repositoryId", required = false) Long repositoryId,
            @RequestParam(value = "repo", required = false) String repo) {
        return queryService.getPullRequest(actor(actor), projectId, repositoryId, repo, pullNumber);
    }

    @GetMapping("/pulls/{pullNumber}/commits")
    public GithubCommitListResult listPrCommits(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable int pullNumber,
            @RequestParam(value = "repositoryId", required = false) Long repositoryId,
            @RequestParam(value = "repo", required = false) String repo,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "20") int perPage) {
        return queryService.listPrCommits(actor(actor), projectId, repositoryId, repo, pullNumber, page, perPage);
    }

    @GetMapping("/pulls/{pullNumber}/files")
    public GithubChangedFileListResult listPrFiles(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable int pullNumber,
            @RequestParam(value = "repositoryId", required = false) Long repositoryId,
            @RequestParam(value = "repo", required = false) String repo,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "50") int perPage) {
        return queryService.listPrFiles(actor(actor), projectId, repositoryId, repo, pullNumber, page, perPage);
    }

    @GetMapping("/pulls/{pullNumber}/reviews")
    public GithubReviewListResult listPrReviews(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable int pullNumber,
            @RequestParam(value = "repositoryId", required = false) Long repositoryId,
            @RequestParam(value = "repo", required = false) String repo,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "20") int perPage) {
        return queryService.listPrReviews(actor(actor), projectId, repositoryId, repo, pullNumber, page, perPage);
    }

    @PostMapping("/commits/list")
    public GithubCommitListResult listRepositoryCommits(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @RequestBody(required = false) ListCommitsRequest request) {
        return queryService.listRepositoryCommits(actor(actor), projectId, request);
    }

    @GetMapping("/commits/{sha}")
    public GithubCommitDto getCommit(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable String sha,
            @RequestParam(value = "repositoryId", required = false) Long repositoryId,
            @RequestParam(value = "repo", required = false) String repo) {
        return queryService.getCommit(actor(actor), projectId, repositoryId, repo, sha);
    }

    private UUID actor(String header) {
        try {
            return UUID.fromString(header);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "X-Actor-Member-Id 헤더가 누락되었거나 UUID 형식이 아닙니다.");
        }
    }
}
