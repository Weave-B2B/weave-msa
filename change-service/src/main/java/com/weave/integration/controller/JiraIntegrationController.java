package com.weave.integration.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.integration.config.IntegrationProperties;
import com.weave.integration.dto.JiraIntegrationDtos.AuthorizeUrlResponse;
import com.weave.integration.dto.JiraIntegrationDtos.JiraConnectionView;
import com.weave.integration.dto.JiraIntegrationDtos.JiraMappingView;
import com.weave.integration.dto.JiraIntegrationDtos.JiraProjectOptionView;
import com.weave.integration.dto.JiraIntegrationDtos.JiraSiteView;
import com.weave.integration.dto.JiraIntegrationDtos.JiraTestResultView;
import com.weave.integration.dto.JiraIntegrationDtos.SaveJiraMappingRequest;
import com.weave.integration.service.JiraIntegrationService;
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
 * 사용자별 Jira OAuth 2.0 연동 및 프로젝트 매핑 API.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/integrations/jira")
@RequiredArgsConstructor
public class JiraIntegrationController {

    private final JiraIntegrationService jiraIntegrationService;
    private final IntegrationProperties properties;
    private final com.weave.integration.service.JiraQueryService jiraQueryService;

    @GetMapping("/authorize-url")
    public ResponseEntity<AuthorizeUrlResponse> authorizeUrl(CurrentMember member) {
        return ResponseEntity.ok(jiraIntegrationService.authorizeUrl(member.companyMemberId()));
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
            reason = "ATLASSIAN_" + error.replaceAll("[^A-Za-z0-9_]", "");
        } else {
            try {
                jiraIntegrationService.completeConnection(code, state);
            } catch (BusinessException e) {
                log.warn("[Jira] 연결 실패: {}", e.getErrorCode().getCode());
                status = "error";
                reason = e.getErrorCode().getCode();
            }
        }
        String frontendRedirectUrl = properties.jira() != null ? properties.jira().frontendRedirectUrl() : null;
        if (!StringUtils.hasText(frontendRedirectUrl)) {
            Map<String, String> body = new LinkedHashMap<>();
            body.put("jira", status);
            if (reason != null) {
                body.put("reason", reason);
            }
            return ResponseEntity.ok(body);
        }
        UriComponentsBuilder target = UriComponentsBuilder.fromUriString(frontendRedirectUrl)
                .queryParam("jira", status);
        if (reason != null) {
            target.queryParam("reason", reason);
        }
        URI location = target.encode().build().toUri();
        return ResponseEntity.status(HttpStatus.FOUND).location(location).build();
    }

    @GetMapping("/connection")
    public ResponseEntity<JiraConnectionView> connection(CurrentMember member) {
        return jiraIntegrationService.getConnection(member.companyMemberId())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @DeleteMapping("/connection")
    public ResponseEntity<Void> disconnect(CurrentMember member) {
        jiraIntegrationService.disconnect(member.companyMemberId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sites")
    public ResponseEntity<List<JiraSiteView>> sites(CurrentMember member) {
        return ResponseEntity.ok(jiraIntegrationService.listSites(member.companyMemberId()));
    }

    @GetMapping("/sites/{cloudId}/projects")
    public ResponseEntity<List<JiraProjectOptionView>> siteProjects(
            CurrentMember member,
            @PathVariable String cloudId) {
        return ResponseEntity.ok(jiraIntegrationService.listSiteProjects(member.companyMemberId(), cloudId));
    }

    @GetMapping("/mappings")
    public ResponseEntity<List<JiraMappingView>> mappings(CurrentMember member) {
        return ResponseEntity.ok(jiraIntegrationService.listMappings(member.companyMemberId()));
    }

    @PutMapping("/mappings/{projectId}")
    public ResponseEntity<JiraMappingView> saveMapping(
            CurrentMember member,
            @PathVariable UUID projectId,
            @Valid @RequestBody SaveJiraMappingRequest request) {
        return ResponseEntity.ok(jiraIntegrationService.saveMapping(member.companyMemberId(), projectId, request));
    }

    @GetMapping("/mappings/{projectId}/shared")
    public ResponseEntity<JiraMappingView> sharedMapping(CurrentMember member, @PathVariable UUID projectId) {
        return jiraQueryService.getSharedMapping(member.companyMemberId(), projectId)
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    public record ShareMappingRequest(@jakarta.validation.constraints.NotNull Boolean shared) {}

    @PutMapping("/mappings/{projectId}/shared")
    public ResponseEntity<JiraMappingView> shareMapping(CurrentMember member, @PathVariable UUID projectId,
            @Valid @RequestBody ShareMappingRequest request) {
        return ResponseEntity.ok(jiraIntegrationService.setMappingShared(
                member.companyMemberId(), projectId, request.shared()));
    }

    @DeleteMapping("/mappings/{projectId}")
    public ResponseEntity<Void> deleteMapping(
            CurrentMember member,
            @PathVariable UUID projectId) {
        jiraIntegrationService.deleteMapping(member.companyMemberId(), projectId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mappings/{projectId}/test")
    public ResponseEntity<JiraTestResultView> testMapping(
            CurrentMember member,
            @PathVariable UUID projectId) {
        return ResponseEntity.ok(jiraIntegrationService.testMapping(member.companyMemberId(), projectId));
    }
}
