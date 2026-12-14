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
            // This value is internal chat history metadata; shared mappings use a scoped identity.
            return jiraQueryService.getHistoryScope(actorMemberId, projectId);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
