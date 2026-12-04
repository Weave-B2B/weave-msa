package com.weave.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.integration.client.JiraCloudClient;
import com.weave.integration.config.IntegrationProperties;
import com.weave.integration.entity.ExternalOAuthConnection;
import com.weave.integration.entity.IntegrationProvider;
import com.weave.integration.entity.ProjectIntegrationMapping;
import com.weave.integration.exception.IntegrationErrorCode;
import com.weave.integration.repository.ExternalOAuthConnectionRepository;
import com.weave.integration.repository.ProjectIntegrationMappingRepository;
import com.weave.integration.service.IntegrationOAuthStateCodec;
import com.weave.integration.service.IntegrationTokenCipher;
import com.weave.integration.service.JiraIntegrationService;
import com.weave.integration.service.JiraQueryService;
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

class JiraIntegrationTest {

    private static final String KEY_BASE64 = Base64.getEncoder().encodeToString(new byte[32]);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-03T10:00:00Z"), ZoneOffset.UTC);

    private IntegrationProperties properties;
    private IntegrationTokenCipher tokenCipher;
    private IntegrationOAuthStateCodec stateCodec;

    @BeforeEach
    void setUp() {
        properties = new IntegrationProperties(
                KEY_BASE64,
                new IntegrationProperties.JiraProperties(
                        true, "client-id", "client-secret",
                        "http://localhost:8080/api/v1/integrations/jira/callback",
                        "http://localhost:5173/#settings-integration",
                        "read:jira-work read:jira-user offline_access",
                        Duration.ofSeconds(10)
                )
        );
        tokenCipher = new IntegrationTokenCipher(properties);
        stateCodec = new IntegrationOAuthStateCodec(tokenCipher, FIXED_CLOCK);
    }

    @Test
    void tokenCipherEncryptsAndDecryptsRoundTrip() {
        String encrypted = tokenCipher.encrypt("secret-refresh-token");
        assertThat(encrypted).isNotEqualTo("secret-refresh-token");
        assertThat(tokenCipher.decrypt(encrypted)).isEqualTo("secret-refresh-token");
    }

    @Test
    void oauthStateVerifiesMemberAndRejectsTampering() {
        UUID memberId = UUID.randomUUID();
        String state = stateCodec.issue(memberId, IntegrationProvider.JIRA);

        IntegrationOAuthStateCodec.VerifiedState verified = stateCodec.verify(state, IntegrationProvider.JIRA);
        assertThat(verified.memberId()).isEqualTo(memberId);
        assertThat(verified.provider()).isEqualTo(IntegrationProvider.JIRA);

        assertThatThrownBy(() -> stateCodec.verify(state + "x", IntegrationProvider.JIRA))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(IntegrationErrorCode.OAUTH_STATE_INVALID);

        assertThatThrownBy(() -> stateCodec.verify(state, IntegrationProvider.GITHUB))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void queryServiceRejectsUnmappedIssueKeyAndIsolatesByActorAndProject() {
        UUID actorId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        OffsetDateTime now = FIXED_CLOCK.instant().atOffset(ZoneOffset.UTC);

        ProjectIntegrationMappingRepository mappingRepo = mock(ProjectIntegrationMappingRepository.class);
        JiraIntegrationService integrationService = mock(JiraIntegrationService.class);
        JiraCloudClient jiraClient = mock(JiraCloudClient.class);
        RunAuthorizationGateway authGateway = mock(RunAuthorizationGateway.class);

        ExternalOAuthConnection conn = ExternalOAuthConnection.connect(
                actorId, IntegrationProvider.JIRA, "cloud-1", "Weave", "https://weave.atlassian.net",
                "acc-1", "user@example.com",
                "enc-ref", "enc-acc", now.plusHours(1), "read:jira-work", "[]", now);
        ProjectIntegrationMapping mapping = ProjectIntegrationMapping.create(
                projectId, actorId, conn, IntegrationProvider.JIRA,
                "cloud-1", "https://weave.atlassian.net", "Weave",
                "10001", "WEAVE", "Weave System", now);

        when(mappingRepo.findByProjectIdAndCompanyMemberIdAndProvider(projectId, actorId, IntegrationProvider.JIRA))
                .thenReturn(Optional.of(mapping));

        JiraQueryService queryService = new JiraQueryService(mappingRepo, integrationService, jiraClient, authGateway);

        JiraQueryService.JiraScopeView scope = queryService.getScope(actorId, projectId);
        assertThat(scope.connected()).isTrue();
        assertThat(scope.jiraProjects()).containsExactly("WEAVE");

        // 매핑되지 않은 다른 Jira 프로젝트 키 조회 차단
        assertThatThrownBy(() -> queryService.getIssue(actorId, projectId, "OTHER-123"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(IntegrationErrorCode.PROJECT_NOT_ALLOWED);

        verify(authGateway, times(2)).assertProjectAccess(actorId, projectId);
    }

    @Test
    void queryServiceReturnsUnconnectedScopeWhenOtherUserConnected() {
        UUID actorB = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();

        ProjectIntegrationMappingRepository mappingRepo = mock(ProjectIntegrationMappingRepository.class);
        JiraIntegrationService integrationService = mock(JiraIntegrationService.class);
        JiraCloudClient jiraClient = mock(JiraCloudClient.class);
        RunAuthorizationGateway authGateway = mock(RunAuthorizationGateway.class);

        when(mappingRepo.findByProjectIdAndCompanyMemberIdAndProvider(projectId, actorB, IntegrationProvider.JIRA))
                .thenReturn(Optional.empty());

        JiraQueryService queryService = new JiraQueryService(mappingRepo, integrationService, jiraClient, authGateway);

        JiraQueryService.JiraScopeView scope = queryService.getScope(actorB, projectId);
        assertThat(scope.connected()).isFalse();
        assertThat(scope.jiraProjects()).isEmpty();
    }
}
