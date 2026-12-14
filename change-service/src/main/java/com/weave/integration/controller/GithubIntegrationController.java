package com.weave.integration.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.integration.config.IntegrationProperties;
import com.weave.integration.dto.GithubIntegrationDtos.GithubAuthorizeUrlResponse;
import com.weave.integration.dto.GithubIntegrationDtos.GithubConnectionView;
import com.weave.integration.dto.GithubIntegrationDtos.GithubRepositoryMappingView;
import com.weave.integration.dto.GithubIntegrationDtos.GithubRepositoryOptionView;
import com.weave.integration.dto.GithubIntegrationDtos.GithubTestResultView;
import com.weave.integration.dto.GithubIntegrationDtos.SaveGithubMappingsRequest;
import com.weave.integration.service.GithubIntegrationService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 사용자별 GitHub App OAuth 연동 및 프로젝트별 복수 저장소 매핑 API.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/integrations/github")
@RequiredArgsConstructor
public class GithubIntegrationController {

    private final GithubIntegrationService githubIntegrationService;
    private final IntegrationProperties properties;

    @GetMapping("/authorize-url")
    public ResponseEntity<GithubAuthorizeUrlResponse> authorizeUrl(CurrentMember member) {
        return ResponseEntity.ok(githubIntegrationService.authorizeUrl(member.companyMemberId()));
    }

    @GetMapping("/callback")
    public ResponseEntity<?> callback(
            @RequestParam(value = "code", required = false) String code,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "error", required = false) String error) {
        String status = "connected";
        String reason = null;
        if (StringUtils.hasText(error)) {
            status = "error";
            reason = "GITHUB_" + error.replaceAll("[^A-Za-z0-9_]", "");
        } else {
            try {
                githubIntegrationService.completeConnection(code, state);
            } catch (BusinessException e) {
                log.warn("[GitHub] 연결 실패: {}", e.getErrorCode().getCode());
                status = "error";
                reason = e.getErrorCode().getCode();
            }
        }
        String frontendRedirectUrl = properties.github() != null ? properties.github().frontendRedirectUrl() : null;
        if (!StringUtils.hasText(frontendRedirectUrl)) {
            Map<String, String> body = new LinkedHashMap<>();
            body.put("github", status);
            if (reason != null) {
                body.put("reason", reason);
            }
            return ResponseEntity.ok(body);
        }
        UriComponentsBuilder target = UriComponentsBuilder.fromUriString(frontendRedirectUrl)
                .queryParam("github", status);
        if (reason != null) {
            target.queryParam("reason", reason);
        }
        URI location = target.encode().build().toUri();
        return ResponseEntity.status(HttpStatus.FOUND).location(location).build();
    }

    @GetMapping("/connection")
    public ResponseEntity<GithubConnectionView> connection(CurrentMember member) {
        return githubIntegrationService.getConnection(member.companyMemberId())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @DeleteMapping("/connection")
    public ResponseEntity<Void> disconnect(CurrentMember member) {
        githubIntegrationService.disconnect(member.companyMemberId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/repositories")
    public ResponseEntity<List<GithubRepositoryOptionView>> repositories(CurrentMember member) {
        return ResponseEntity.ok(githubIntegrationService.listAccessibleRepositories(member.companyMemberId()));
    }

    @GetMapping("/mappings")
    public ResponseEntity<List<GithubRepositoryMappingView>> mappings(
            CurrentMember member,
            @RequestParam(value = "projectId", required = false) UUID projectId) {
        return ResponseEntity.ok(githubIntegrationService.listMappings(member.companyMemberId(), projectId));
    }

    @PutMapping("/mappings/{projectId}")
    public ResponseEntity<List<GithubRepositoryMappingView>> saveMappings(
            CurrentMember member,
            @PathVariable UUID projectId,
            @Valid @RequestBody SaveGithubMappingsRequest request) {
        return ResponseEntity.ok(githubIntegrationService.saveMappings(member.companyMemberId(), projectId, request));
    }

    @DeleteMapping("/mappings/{projectId}")
    public ResponseEntity<Void> deleteProjectMappings(
            CurrentMember member,
            @PathVariable UUID projectId) {
        githubIntegrationService.deleteProjectMappings(member.companyMemberId(), projectId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/mappings/{projectId}/{githubRepoId}")
    public ResponseEntity<Void> deleteSingleMapping(
            CurrentMember member,
            @PathVariable UUID projectId,
            @PathVariable long githubRepoId) {
        githubIntegrationService.deleteSingleMapping(member.companyMemberId(), projectId, githubRepoId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mappings/{projectId}/test")
    public ResponseEntity<GithubTestResultView> testMappings(
            CurrentMember member,
            @PathVariable UUID projectId) {
        return ResponseEntity.ok(githubIntegrationService.testMappings(member.companyMemberId(), projectId));
    }
}
