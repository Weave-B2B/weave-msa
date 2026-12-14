package com.weave.integration.facade;

import com.weave.integration.service.GithubQueryService;
import com.weave.integration.service.GithubQueryService.GithubRepoRefDto;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 타 모듈(Chat 등)에 노출하는 GitHub 연동 공개 Facade.
 */
@Component
@RequiredArgsConstructor
public class GithubIntegrationFacade {

    private final GithubQueryService githubQueryService;

    public boolean hasActiveGithubAccess(UUID actorMemberId, UUID projectId) {
        try {
            return githubQueryService.getScope(actorMemberId, projectId).connected();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public List<Long> getActiveGithubRepoIds(UUID actorMemberId, UUID projectId) {
        try {
            var scope = githubQueryService.getScope(actorMemberId, projectId);
            if (!scope.connected() || scope.repositories() == null) {
                return List.of();
            }
            return scope.repositories().stream()
                    .map(GithubRepoRefDto::repositoryId)
                    .toList();
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    public List<String> getActiveGithubRepoFullNames(UUID actorMemberId, UUID projectId) {
        try {
            var scope = githubQueryService.getScope(actorMemberId, projectId);
            if (!scope.connected() || scope.repositories() == null) {
                return List.of();
            }
            return scope.repositories().stream()
                    .map(GithubRepoRefDto::fullName)
                    .toList();
        } catch (RuntimeException ex) {
            return List.of();
        }
    }
}
