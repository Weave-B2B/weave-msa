package com.weave.integration.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.integration.exception.IntegrationErrorCode;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service @RequiredArgsConstructor
public class ProjectWorkService {
    private final JiraQueryService jira;
    private final IntegrationTokenCipher cipher;
    private final ObjectMapper mapper;
    public record Cursor(UUID actor, UUID project, String site, java.util.List<String> keys, String query, String next, long expires) {}
    public record Page(JiraQueryService.JiraScopeView scope, java.util.List<JiraQueryService.WorkItem> items, String nextCursor, Instant fetchedAt) {}
    public Page list(UUID actor, UUID project, String query, String cursor) {
        String normalized = query == null ? "" : query.trim();
        if (normalized.length() > 200 || (cursor != null && cursor.length() > 12000)) throw invalid();
        var scope = jira.getScope(actor, project);
        String next = null;
        if (cursor != null && !cursor.isBlank()) {
            try {
                var value = mapper.readValue(cipher.decrypt(cursor), Cursor.class);
                if (!actor.equals(value.actor()) || !project.equals(value.project()) || !normalized.equals(value.query())
                        || !java.util.Objects.equals(scope.siteUrl(), value.site()) || !scope.jiraProjects().equals(value.keys())
                        || value.expires() < Instant.now().getEpochSecond()) throw invalid();
                next = value.next();
            } catch (Exception error) { throw invalid(); }
        }
        var page = jira.listWork(actor, project, normalized, next);
        String nextCursor = null;
        if (page.nextPageToken() != null) {
            try { nextCursor = cipher.encrypt(mapper.writeValueAsString(new Cursor(actor, project, page.scope().siteUrl(), page.scope().jiraProjects(), normalized, page.nextPageToken(), Instant.now().plusSeconds(900).getEpochSecond()))); }
            catch (Exception error) { throw new IllegalStateException("업무 페이지 정보를 만들 수 없습니다.", error); }
        }
        return new Page(page.scope(), page.items(), nextCursor, page.fetchedAt());
    }
    private static BusinessException invalid() { return new BusinessException(IntegrationErrorCode.INVALID_INPUT, "업무 조회 조건이나 페이지 정보가 변경되었습니다. 처음부터 다시 조회해 주세요."); }
}
