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
}
