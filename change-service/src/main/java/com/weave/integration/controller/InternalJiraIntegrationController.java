package com.weave.integration.controller;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.integration.service.JiraQueryService;
import com.weave.integration.service.JiraQueryService.EpicProgressDto;
import com.weave.integration.service.JiraQueryService.FilterSearchRequest;
import com.weave.integration.service.JiraQueryService.JiraChangelogEntryDto;
import com.weave.integration.service.JiraQueryService.JiraIssueDto;
import com.weave.integration.service.JiraQueryService.JiraScopeView;
import com.weave.integration.service.JiraQueryService.JiraWorklogDto;
import com.weave.integration.service.JiraQueryService.ProjectCatalogDto;
import com.weave.integration.service.JiraQueryService.RelatedIssuesDto;
import com.weave.integration.service.JiraQueryService.SearchRequest;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 서버 전용 내부 Jira 조회 API.
 * X-Internal-Token은 InternalRunWebConfig의 인터셉터(/internal/**)가 검증한다.
 */
@RestController
@RequestMapping("/internal/v1/integrations/jira/projects/{projectId}")
@RequiredArgsConstructor
public class InternalJiraIntegrationController {

    private static final String ACTOR_HEADER = "X-Actor-Member-Id";

    private final JiraQueryService queryService;

    @GetMapping("/scope")
    public JiraScopeView scope(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId) {
        return queryService.getScope(actor(actor), projectId);
    }

    @PostMapping("/search")
    public List<JiraIssueDto> search(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @RequestBody SearchRequest request) {
        return queryService.searchIssues(actor(actor), projectId, request);
    }

    @GetMapping("/issues/{issueKey}")
    public JiraIssueDto issue(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable String issueKey) {
        return queryService.getIssue(actor(actor), projectId, issueKey);
    }

    @GetMapping("/epics/{epicKey}/progress")
    public EpicProgressDto epicProgress(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable String epicKey) {
        return queryService.getEpicProgress(actor(actor), projectId, epicKey);
    }

    @GetMapping("/catalog")
    public ProjectCatalogDto catalog(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId) {
        return queryService.getCatalog(actor(actor), projectId);
    }

    @GetMapping("/issues/{issueKey}/worklogs")
    public List<JiraWorklogDto> worklogs(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable String issueKey) {
        return queryService.getWorklogs(actor(actor), projectId, issueKey);
    }

    @GetMapping("/issues/{issueKey}/changelog")
    public List<JiraChangelogEntryDto> changelog(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable String issueKey) {
        return queryService.getChangelog(actor(actor), projectId, issueKey);
    }

    @GetMapping("/issues/{issueKey}/related")
    public RelatedIssuesDto relatedIssues(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @PathVariable String issueKey) {
        return queryService.getRelatedIssues(actor(actor), projectId, issueKey);
    }

    @PostMapping("/issues/filter")
    public List<JiraIssueDto> filterIssues(
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @PathVariable UUID projectId,
            @RequestBody FilterSearchRequest request) {
        return queryService.filterIssues(actor(actor), projectId, request);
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
