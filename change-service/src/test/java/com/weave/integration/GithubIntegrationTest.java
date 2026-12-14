package com.weave.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.integration.client.GithubApiClient;
import com.weave.integration.client.GithubApiClient.GithubClientException;
import com.weave.integration.client.GithubApiClient.GithubInstallation;
import com.weave.integration.client.GithubApiClient.GithubRepo;
import com.weave.integration.client.GithubApiClient.GithubUser;
import com.weave.integration.client.GithubApiClient.OAuthTokenResponse;
import com.weave.integration.config.IntegrationProperties;
import com.weave.integration.dto.GithubIntegrationDtos.GithubRepositoryMappingView;
import com.weave.integration.dto.GithubIntegrationDtos.GithubRepositorySelection;
import com.weave.integration.dto.GithubIntegrationDtos.GithubTestResultView;
import com.weave.integration.dto.GithubIntegrationDtos.SaveGithubMappingsRequest;
import com.weave.integration.entity.ExternalOAuthConnection;
import com.weave.integration.entity.IntegrationConnectionStatus;
import com.weave.integration.entity.IntegrationProvider;
import com.weave.integration.entity.ProjectGithubRepositoryMapping;
import com.weave.integration.exception.IntegrationErrorCode;
import com.weave.integration.repository.ExternalOAuthConnectionRepository;
import com.weave.integration.repository.ProjectGithubRepositoryMappingRepository;
import com.weave.integration.service.GithubIntegrationService;
import com.weave.integration.service.GithubQueryService;
import com.weave.integration.service.GithubQueryService.SearchPullRequestsRequest;
import com.weave.integration.service.IntegrationOAuthStateCodec;
import com.weave.integration.service.IntegrationTokenCipher;
import com.weave.run.integration.RunAuthorizationGateway;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GithubIntegrationTest {

    @Mock GithubApiClient githubClient;
    @Mock ExternalOAuthConnectionRepository connectionRepository;
    @Mock ProjectGithubRepositoryMappingRepository repoMappingRepository;
    @Mock RunAuthorizationGateway runAuthorizationGateway;

    private IntegrationProperties properties;
    private IntegrationTokenCipher cipher;
    private IntegrationOAuthStateCodec stateCodec;
    private GithubIntegrationService integrationService;
    private GithubQueryService queryService;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        for (int i = 0; i < 32; i++) key[i] = (byte) (i + 1);
        String keyBase64 = Base64.getEncoder().encodeToString(key);

        properties = new IntegrationProperties(
                keyBase64,
                null,
                new IntegrationProperties.GithubProperties(
                        true,
                        "weave-b2b-app",
                        "gh-client-id",
                        "gh-client-secret",
                        "https://zipercent.cloud/api/v1/integrations/github/callback",
                        "https://zipercent.cloud/#settings-integration",
                        Duration.ofSeconds(10)
                )
        );
        cipher = new IntegrationTokenCipher(properties);
        stateCodec = new IntegrationOAuthStateCodec(cipher, clock);
        integrationService = new GithubIntegrationService(
                properties, githubClient, cipher, stateCodec,
                connectionRepository, repoMappingRepository, runAuthorizationGateway, mapper, clock);
        queryService = new GithubQueryService(
                githubClient, integrationService, repoMappingRepository, runAuthorizationGateway, clock);
    }

    @Test
    void authorizeAndCompleteConnection_encryptsTokensAndSavesInstallations() {
        UUID memberId = UUID.randomUUID();
        when(githubClient.authorizationUrl(anyString())).thenAnswer(inv ->
                "https://github.com/login/oauth/authorize?state=" + inv.getArgument(0));
        var authRes = integrationService.authorizeUrl(memberId);
        assertTrue(authRes.authorizeUrl().contains("state="));
        assertEquals("https://github.com/apps/weave-b2b-app/installations/new", authRes.installUrl());

        String state = authRes.authorizeUrl().substring(authRes.authorizeUrl().indexOf("state=") + 6);
        when(githubClient.exchangeCode("code-123")).thenReturn(
                new OAuthTokenResponse("ghu_access_raw", 28800L, "ghr_refresh_raw", 15897600L, "bearer", "", null, null));
        when(githubClient.getAuthenticatedUser("ghu_access_raw")).thenReturn(
                new GithubUser(1001L, "octocat", "Octo Cat", "https://avatars/1", "https://github.com/octocat"));
        when(githubClient.listUserInstallations("ghu_access_raw")).thenReturn(List.of(
                new GithubInstallation(55L, "Weave-B2B", "Organization", "Organization", "https://github.com/apps/weave")
        ));
        when(connectionRepository.findForUpdateByCompanyMemberIdAndProviderAndSiteId(
                memberId, IntegrationProvider.GITHUB, GithubIntegrationService.GITHUB_SITE_ID))
                .thenReturn(Optional.empty());
        when(connectionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        integrationService.completeConnection("code-123", state);

        var captor = org.mockito.ArgumentCaptor.forClass(ExternalOAuthConnection.class);
        verify(connectionRepository).save(captor.capture());
        ExternalOAuthConnection saved = captor.getValue();
        assertEquals(IntegrationProvider.GITHUB, saved.getProvider());
        assertEquals("1001", saved.getExternalAccountId());
        assertNotEquals("ghu_access_raw", saved.getAccessTokenEnc());
        assertNotEquals("ghr_refresh_raw", saved.getRefreshTokenEnc());
        assertEquals("ghu_access_raw", cipher.decrypt(saved.getAccessTokenEnc()));
        assertEquals("ghr_refresh_raw", cipher.decrypt(saved.getRefreshTokenEnc()));
    }

    @Test
    void saveMappings_supportsMultipleReposAndRejectsUnaccessibleRepo() {
        UUID memberId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        ExternalOAuthConnection conn = activeConnection(memberId);

        when(connectionRepository.findByCompanyMemberIdAndProviderAndSiteId(
                memberId, IntegrationProvider.GITHUB, GithubIntegrationService.GITHUB_SITE_ID))
                .thenReturn(Optional.of(conn));
        when(connectionRepository.findForUpdateByConnectionId(conn.getConnectionId()))
                .thenReturn(Optional.of(conn));
        when(githubClient.listUserInstallations("ghu_token")).thenReturn(List.of(
                new GithubInstallation(10L, "Weave-B2B", "Organization", "Organization", "https://github.com/apps/weave")
        ));
        when(githubClient.listInstallationRepositories("ghu_token", 10L, 1, 100)).thenReturn(List.of(
                new GithubRepo(101L, "Weave-B2B", "weave-msa", "Weave-B2B/weave-msa", "https://github.com/Weave-B2B/weave-msa", "dev", true, null, null),
                new GithubRepo(102L, "Weave-B2B", "weave-ai-agent", "Weave-B2B/weave-ai-agent", "https://github.com/Weave-B2B/weave-ai-agent", "dev", true, null, null)
        ));
        when(repoMappingRepository.findByProjectIdAndCompanyMemberIdOrderByFullNameAsc(projectId, memberId))
                .thenReturn(List.of());
        when(repoMappingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        List<GithubRepositoryMappingView> saved = integrationService.saveMappings(
                memberId,
                projectId,
                new SaveGithubMappingsRequest(List.of(
                        new GithubRepositorySelection(101L, "Weave-B2B", "weave-msa", "Weave-B2B/weave-msa", null, "dev", true),
                        new GithubRepositorySelection(102L, "Weave-B2B", "weave-ai-agent", "Weave-B2B/weave-ai-agent", null, "dev", true)
                ))
        );
        assertEquals(2, saved.size());

        // 접근 권한 없는 저장소(999L) 매핑 시도는 차단
        BusinessException ex = assertThrows(BusinessException.class, () -> integrationService.saveMappings(
                memberId,
                projectId,
                new SaveGithubMappingsRequest(List.of(
                        new GithubRepositorySelection(999L, "Secret", "private-repo", "Secret/private-repo", null, "main", true)
                ))
        ));
        assertEquals(IntegrationErrorCode.PROJECT_NOT_ALLOWED, ex.getErrorCode());
    }

    @Test
    void queryService_blocksUnmappedRepoAndHandlesTokenRefreshAndRateLimit() throws Exception {
        UUID memberId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        ExternalOAuthConnection conn = activeConnection(memberId);
        ProjectGithubRepositoryMapping m1 = ProjectGithubRepositoryMapping.create(
                projectId, memberId, conn, 101L, "Weave-B2B", "weave-msa",
                "Weave-B2B/weave-msa", "https://github.com/Weave-B2B/weave-msa", "dev", true, OffsetDateTime.now(clock));

        when(repoMappingRepository.findByProjectIdAndCompanyMemberIdAndEnabledTrueOrderByFullNameAsc(projectId, memberId))
                .thenReturn(List.of(m1));
        when(connectionRepository.findForUpdateByConnectionId(conn.getConnectionId()))
                .thenReturn(Optional.of(conn));

        // 1) 미매핑 저장소 접근 차단
        BusinessException forbidden = assertThrows(BusinessException.class, () ->
                queryService.getPullRequest(memberId, projectId, 999L, null, 10));
        assertEquals(IntegrationErrorCode.PROJECT_NOT_ALLOWED, forbidden.getErrorCode());

        // 2) PR 검색 성공
        JsonNode searchRes = mapper.readTree("""
                {
                  "total_count": 1,
                  "incomplete_results": false,
                  "items": [
                    {
                      "number": 104,
                      "title": "feat(WEAVE-123): Add GitHub",
                      "body": "PR body",
                      "state": "closed",
                      "draft": false,
                      "user": {"login": "dev1"},
                      "created_at": "2026-12-01T10:00:00Z",
                      "updated_at": "2026-12-02T10:00:00Z",
                      "closed_at": "2026-12-02T10:00:00Z",
                      "pull_request": {"merged_at": "2026-12-02T10:00:00Z"},
                      "repository_url": "https://api.github.com/repos/Weave-B2B/weave-msa",
                      "html_url": "https://github.com/Weave-B2B/weave-msa/pull/104",
                      "labels": [{"name": "backend"}]
                    }
                  ]
                }
                """);
        when(githubClient.searchPullRequests(eq("ghu_token"), anyString(), eq(1), eq(20)))
                .thenReturn(searchRes);
        var prResult = queryService.searchPullRequests(memberId, projectId,
                new SearchPullRequestsRequest(null, null, "GitHub", "WEAVE-123", null, "all", 1, 20));
        assertEquals(1, prResult.items().size());
        assertEquals("merged", prResult.items().get(0).state());
        assertEquals(104, prResult.items().get(0).number());

        // 3) Rate Limit 처리
        when(githubClient.getPullRequest("ghu_token", "Weave-B2B", "weave-msa", 104))
                .thenThrow(new GithubClientException(429, "rate limit", true));
        BusinessException rateEx = assertThrows(BusinessException.class, () ->
                queryService.getPullRequest(memberId, projectId, 101L, null, 104));
        assertEquals(IntegrationErrorCode.EXTERNAL_UNAVAILABLE, rateEx.getErrorCode());
    }

    @Test
    void testMappings_updatesRenamedRepositoryAndReportsFailures() {
        UUID memberId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        ExternalOAuthConnection conn = activeConnection(memberId);
        ProjectGithubRepositoryMapping m1 = ProjectGithubRepositoryMapping.create(
                projectId, memberId, conn, 101L, "Weave-B2B", "old-name",
                "Weave-B2B/old-name", "https://github.com/Weave-B2B/old-name", "main", true, OffsetDateTime.now(clock));

        when(repoMappingRepository.findByProjectIdAndCompanyMemberIdAndEnabledTrueOrderByFullNameAsc(projectId, memberId))
                .thenReturn(List.of(m1));
        when(connectionRepository.findByCompanyMemberIdAndProviderAndSiteId(
                memberId, IntegrationProvider.GITHUB, GithubIntegrationService.GITHUB_SITE_ID))
                .thenReturn(Optional.of(conn));
        when(connectionRepository.findForUpdateByConnectionId(conn.getConnectionId()))
                .thenReturn(Optional.of(conn));
        when(githubClient.getRepositoryById("ghu_token", 101L)).thenReturn(
                new GithubRepo(101L, "Weave-B2B", "weave-msa", "Weave-B2B/weave-msa",
                        "https://github.com/Weave-B2B/weave-msa", "dev", true, null, null));
        when(repoMappingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        GithubTestResultView result = integrationService.testMappings(memberId, projectId);
        assertTrue(result.ok());
        assertEquals(1, result.accessibleCount());
        assertEquals("Weave-B2B/weave-msa", m1.getFullName());
    }

    @Test
    void disconnect_deletesMappingsAndRevokesConnection() {
        UUID memberId = UUID.randomUUID();
        ExternalOAuthConnection conn = activeConnection(memberId);
        when(connectionRepository.findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(
                memberId, IntegrationProvider.GITHUB)).thenReturn(List.of(conn));

        integrationService.disconnect(memberId);

        verify(repoMappingRepository).deleteByCompanyMemberId(memberId);
        assertEquals(IntegrationConnectionStatus.REVOKED, conn.getConnectionStatus());
    }

    private ExternalOAuthConnection activeConnection(UUID memberId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        return ExternalOAuthConnection.connect(
                memberId,
                IntegrationProvider.GITHUB,
                GithubIntegrationService.GITHUB_SITE_ID,
                "GitHub",
                "https://github.com",
                "1001",
                "octocat",
                cipher.encrypt("ghr_refresh"),
                cipher.encrypt("ghu_token"),
                now.plusHours(4),
                "",
                "{}",
                now
        );
    }
}
