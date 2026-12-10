package com.weave.integration.facade;

import com.weave.integration.service.JiraQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class JiraIntegrationFacade {

    private final JiraQueryService jiraQueryService;

    public boolean hasActiveJiraAccess(UUID actorMemberId, UUID projectId) {
        try {
            return jiraQueryService.getScope(actorMemberId, projectId).connected();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public String getActiveJiraProjectKey(UUID actorMemberId, UUID projectId) {
        try {
            var scope = jiraQueryService.getScope(actorMemberId, projectId);
            if (!scope.connected() || scope.jiraProjects() == null || scope.jiraProjects().isEmpty()) {
                return null;
            }
            return scope.jiraProjects().get(0);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
