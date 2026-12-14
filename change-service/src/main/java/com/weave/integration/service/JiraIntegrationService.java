package com.weave.integration.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.integration.client.JiraCloudClient;
import com.weave.integration.client.JiraCloudClient.AccessibleResource;
import com.weave.integration.client.JiraCloudClient.JiraClientException;
import com.weave.integration.client.JiraCloudClient.JiraMyself;
import com.weave.integration.client.JiraCloudClient.JiraProjectItem;
import com.weave.integration.client.JiraCloudClient.OAuthTokenResponse;
import com.weave.integration.config.IntegrationProperties;
import com.weave.integration.dto.JiraIntegrationDtos.AuthorizeUrlResponse;
import com.weave.integration.dto.JiraIntegrationDtos.JiraConnectionView;
import com.weave.integration.dto.JiraIntegrationDtos.JiraMappingView;
import com.weave.integration.dto.JiraIntegrationDtos.JiraProjectOptionView;
import com.weave.integration.dto.JiraIntegrationDtos.JiraSiteView;
import com.weave.integration.dto.JiraIntegrationDtos.JiraTestResultView;
import com.weave.integration.dto.JiraIntegrationDtos.SaveJiraMappingRequest;
import com.weave.integration.entity.ExternalOAuthConnection;
import com.weave.integration.entity.IntegrationConnectionStatus;
import com.weave.integration.entity.IntegrationProvider;
import com.weave.integration.entity.ProjectIntegrationMapping;
import com.weave.integration.exception.IntegrationErrorCode;
import com.weave.integration.repository.ExternalOAuthConnectionRepository;
import com.weave.integration.repository.ProjectIntegrationMappingRepository;
import com.weave.run.integration.RunAuthorizationGateway;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 사용자별 · Jira 사이트(cloudId)별 OAuth 2.0 연결 및 Weave 프로젝트별 Jira 프로젝트 매핑 관리.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JiraIntegrationService {

    private final ExternalOAuthConnectionRepository connectionRepository;
    private final ProjectIntegrationMappingRepository mappingRepository;
    private final JiraCloudClient jiraClient;
    private final IntegrationProperties properties;
    private final IntegrationTokenCipher tokenCipher;
    private final IntegrationOAuthStateCodec stateCodec;
    private final RunAuthorizationGateway authorizationGateway;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AuthorizeUrlResponse authorizeUrl(UUID companyMemberId) {
        requireConfigured();
        if (companyMemberId == null) {
            throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "구성원 ID가 필요합니다.");
        }
        String state = stateCodec.issue(companyMemberId, IntegrationProvider.JIRA);
        return new AuthorizeUrlResponse(jiraClient.authorizationUrl(state));
    }

    @Transactional
    public JiraConnectionView completeConnection(String code, String state) {
        requireConfigured();
        IntegrationOAuthStateCodec.VerifiedState verified = stateCodec.verify(state, IntegrationProvider.JIRA);
        if (!StringUtils.hasText(code)) {
            throw new BusinessException(IntegrationErrorCode.OAUTH_CODE_INVALID);
        }
        OAuthTokenResponse token;
        try {
            token = jiraClient.exchangeCode(code);
        } catch (JiraClientException e) {
            log.warn("[Jira] 인가 코드 교환 실패: status={}", e.statusCode());
            throw new BusinessException(IntegrationErrorCode.OAUTH_CODE_INVALID);
        }
        if (!StringUtils.hasText(token.refreshToken())) {
            throw new BusinessException(IntegrationErrorCode.OAUTH_NO_REFRESH_TOKEN);
        }

        List<AccessibleResource> resources;
        try {
            resources = jiraClient.getAccessibleResources(token.accessToken());
        } catch (JiraClientException e) {
            log.warn("[Jira] 접근 가능 사이트 조회 실패: status={}", e.statusCode());
            throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE);
        }
        if (resources.isEmpty()) {
            throw new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED,
                    "접근 가능한 Jira 사이트가 없습니다.");
        }

        String accountId = null;
        String accountLabel = null;
        try {
            JiraMyself myself = jiraClient.getMyself(token.accessToken(), resources.get(0).id());
            if (myself != null) {
                accountId = myself.accountId();
                accountLabel = StringUtils.hasText(myself.emailAddress())
                        ? myself.emailAddress()
                        : myself.displayName();
            }
        } catch (JiraClientException e) {
            log.warn("[Jira] 사용자 메타 조회 일부 실패: status={}", e.statusCode());
        }

        OffsetDateTime now = now();
        OffsetDateTime expiresAt = expiresAt(token.expiresIn(), now);
        String refreshEnc = tokenCipher.encrypt(token.refreshToken());
        String accessEnc = tokenCipher.encrypt(token.accessToken());
        String metadataJson = toJson(resources);
        String scopes = StringUtils.hasText(token.scope()) ? token.scope() : properties.jira().scopes();

        final String finalAccountId = accountId;
        final String finalAccountLabel = accountLabel;
        UUID memberId = verified.memberId();

        ExternalOAuthConnection lastSaved = null;
        for (AccessibleResource site : resources) {
            String siteId = site.id();
            String siteName = site.name();
            String siteUrl = normalizeUrl(site.url());
            lastSaved = connectionRepository
                    .findForUpdateByCompanyMemberIdAndProviderAndSiteId(memberId, IntegrationProvider.JIRA, siteId)
                    .map(existing -> {
                        existing.reconnect(siteName, siteUrl, finalAccountId, finalAccountLabel,
                                refreshEnc, accessEnc, expiresAt, scopes, metadataJson, now);
                        return existing;
                    })
                    .orElseGet(() -> connectionRepository.save(ExternalOAuthConnection.connect(
                            memberId, IntegrationProvider.JIRA, siteId, siteName, siteUrl,
                            finalAccountId, finalAccountLabel,
                            refreshEnc, accessEnc, expiresAt, scopes, metadataJson, now)));
        }

        log.info("[Jira] OAuth 사이트별 연결 완료. memberId={}, sites={}", memberId, resources.size());
        return JiraConnectionView.from(lastSaved);
    }

    @Transactional(readOnly = true)
    public Optional<JiraConnectionView> getConnection(UUID companyMemberId) {
        return connectionRepository
                .findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(companyMemberId, IntegrationProvider.JIRA)
                .stream()
                .filter(c -> c.getConnectionStatus() != IntegrationConnectionStatus.REVOKED)
                .findFirst()
                .map(JiraConnectionView::from);
    }

    @Transactional
    public void disconnect(UUID companyMemberId) {
        mappingRepository.deleteAllByCompanyMemberIdAndProvider(companyMemberId, IntegrationProvider.JIRA);
        OffsetDateTime now = now();
        connectionRepository
                .findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(companyMemberId, IntegrationProvider.JIRA)
                .forEach(conn -> conn.disconnect(now));
        log.info("[Jira] 모든 Jira 연결 및 매핑 해제 완료. memberId={}", companyMemberId);
    }

    @Transactional(readOnly = true)
    public List<JiraSiteView> listSites(UUID companyMemberId) {
        List<ExternalOAuthConnection> activeConnections = connectionRepository
                .findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(companyMemberId, IntegrationProvider.JIRA)
                .stream()
                .filter(ExternalOAuthConnection::isActive)
                .toList();
        if (activeConnections.isEmpty()) {
            throw new BusinessException(IntegrationErrorCode.CONNECTION_NOT_FOUND);
        }
        return activeConnections.stream()
                .map(c -> new JiraSiteView(
                        c.getSiteId(),
                        StringUtils.hasText(c.getSiteName()) ? c.getSiteName() : c.getSiteId(),
                        c.getSiteUrl() != null ? c.getSiteUrl() : ""))
                .toList();
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public List<JiraProjectOptionView> listSiteProjects(UUID companyMemberId, String cloudId) {
        ExternalOAuthConnection conn = requireActiveSiteConnection(companyMemberId, cloudId);
        String accessToken = getValidAccessTokenByConnectionId(conn.getConnectionId(), false);
        try {
            return toProjectOptions(jiraClient.listProjects(accessToken, cloudId));
        } catch (JiraClientException e) {
            if (e.isAuthError()) {
                String refreshed = getValidAccessTokenByConnectionId(conn.getConnectionId(), true);
                try {
                    return toProjectOptions(jiraClient.listProjects(refreshed, cloudId));
                } catch (JiraClientException retryEx) {
                    throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE);
                }
            }
            throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE);
        }
    }

    private List<JiraProjectOptionView> toProjectOptions(List<JiraProjectItem> items) {
        return items.stream()
                .map(p -> new JiraProjectOptionView(p.id(), p.key(), p.name()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<JiraMappingView> listMappings(UUID companyMemberId) {
        return mappingRepository.findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(
                        companyMemberId, IntegrationProvider.JIRA)
                .stream()
                .map(JiraMappingView::from)
                .toList();
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public JiraMappingView saveMapping(UUID companyMemberId, UUID projectId, SaveJiraMappingRequest request) {
        authorizationGateway.assertProjectAccess(companyMemberId, projectId);
        ExternalOAuthConnection connection = requireActiveSiteConnection(companyMemberId, request.cloudId());
        String accessToken = getValidAccessTokenByConnectionId(connection.getConnectionId(), false);

        JiraProjectItem project = findAccessibleProject(
                connection.getConnectionId(), accessToken, connection.getSiteId(), request.jiraProjectKey());

        OffsetDateTime now = now();
        String siteUrl = normalizeUrl(connection.getSiteUrl());
        String siteName = StringUtils.hasText(connection.getSiteName()) ? connection.getSiteName() : connection.getSiteId();

        ProjectIntegrationMapping mapping = mappingRepository
                .findByProjectIdAndCompanyMemberIdAndProvider(projectId, companyMemberId, IntegrationProvider.JIRA)
                .map(existing -> {
                    existing.updateMapping(connection, connection.getSiteId(), siteUrl, siteName,
                            project.id(), project.key(), project.name(), now);
                    return existing;
                })
                .orElseGet(() -> ProjectIntegrationMapping.create(
                        projectId, companyMemberId, connection, IntegrationProvider.JIRA,
                        connection.getSiteId(), siteUrl, siteName,
                        project.id(), project.key(), project.name(), now));

        ProjectIntegrationMapping saved = mappingRepository.save(mapping);
        log.info("[Jira] 프로젝트 매핑 저장. projectId={}, memberId={}, siteId={}, jiraKey={}",
                projectId, companyMemberId, connection.getSiteId(), project.key());
        return JiraMappingView.from(saved);
    }

    @Transactional
    public JiraMappingView setMappingShared(UUID companyMemberId, UUID projectId, boolean shared) {
        authorizationGateway.assertCanShareProjectIntegration(companyMemberId, projectId);
        ProjectIntegrationMapping mapping = mappingRepository
                .findByProjectIdAndCompanyMemberIdAndProvider(projectId, companyMemberId, IntegrationProvider.JIRA)
                .orElseThrow(() -> new BusinessException(IntegrationErrorCode.MAPPING_NOT_FOUND));
        if (shared) {
            if (!mapping.isEnabled() || !mapping.getConnection().isActive()) {
                throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
            }
            var existing = mappingRepository.findByProjectIdAndProviderAndSharedWithProjectTrue(projectId, IntegrationProvider.JIRA);
            if (existing.isPresent() && !existing.get().getMappingId().equals(mapping.getMappingId())) {
                throw new BusinessException(IntegrationErrorCode.INVALID_INPUT, "다른 관리자가 이미 공유한 Jira 연결이 있습니다.");
            }
        }
        mapping.setSharedWithProject(shared, now());
        return JiraMappingView.from(mappingRepository.saveAndFlush(mapping));
    }

    @Transactional
    public void deleteMapping(UUID companyMemberId, UUID projectId) {
        authorizationGateway.assertProjectAccess(companyMemberId, projectId);
        mappingRepository.findByProjectIdAndCompanyMemberIdAndProvider(projectId, companyMemberId, IntegrationProvider.JIRA)
                .ifPresent(mappingRepository::delete);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public JiraTestResultView testMapping(UUID companyMemberId, UUID projectId) {
        authorizationGateway.assertProjectAccess(companyMemberId, projectId);
        ProjectIntegrationMapping mapping = mappingRepository
                .findByProjectIdAndCompanyMemberIdAndProvider(projectId, companyMemberId, IntegrationProvider.JIRA)
                .orElseThrow(() -> new BusinessException(IntegrationErrorCode.MAPPING_NOT_FOUND));

        UUID connectionId = mapping.getConnection().getConnectionId();
        String accessToken = getValidAccessTokenByConnectionId(connectionId, false);
        try {
            jiraClient.searchJql(accessToken, mapping.getSiteId(),
                    "project = " + mapping.getExternalProjectKey() + " ORDER BY updated DESC",
                    List.of("summary"), 1);
        } catch (JiraClientException e) {
            if (e.isAuthError()) {
                String refreshed = getValidAccessTokenByConnectionId(connectionId, true);
                try {
                    jiraClient.searchJql(refreshed, mapping.getSiteId(),
                            "project = " + mapping.getExternalProjectKey() + " ORDER BY updated DESC",
                            List.of("summary"), 1);
                } catch (JiraClientException retryEx) {
                    return new JiraTestResultView(false, "Jira 프로젝트 조회 권한을 확인해 주세요.", now());
                }
            } else {
                return new JiraTestResultView(false, "Jira 연결 테스트 실패 (" + e.statusCode() + ")", now());
            }
        }
        OffsetDateTime testedAt = now();
        mapping.markTested(testedAt);
        mappingRepository.save(mapping);
        return new JiraTestResultView(true,
                mapping.getExternalProjectKey() + " 프로젝트 연결이 정상입니다.", testedAt);
    }

    /**
     * 특정 연결(connectionId)의 유효한 Jira access_token을 반환한다.
     * 만료 임박/강제 갱신 시 row lock 하에 refresh_token을 회전·갱신한다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public String getValidAccessTokenByConnectionId(UUID connectionId, boolean forceRefresh) {
        requireConfigured();
        ExternalOAuthConnection conn = connectionRepository
                .findForUpdateByConnectionId(connectionId)
                .orElseThrow(() -> new BusinessException(IntegrationErrorCode.CONNECTION_NOT_FOUND));
        if (conn.getConnectionStatus() == IntegrationConnectionStatus.REVOKED) {
            throw new BusinessException(IntegrationErrorCode.CONNECTION_NOT_FOUND);
        }
        if (conn.getConnectionStatus() == IntegrationConnectionStatus.EXPIRED) {
            throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }

        OffsetDateTime now = now();
        if (!forceRefresh
                && StringUtils.hasText(conn.getAccessTokenEnc())
                && conn.getAccessTokenExpiresAt() != null
                && conn.getAccessTokenExpiresAt().isAfter(now.plusSeconds(60))) {
            return tokenCipher.decrypt(conn.getAccessTokenEnc());
        }

        if (!StringUtils.hasText(conn.getRefreshTokenEnc())) {
            conn.markExpired(now);
            connectionRepository.save(conn);
            throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }

        String refreshToken = tokenCipher.decrypt(conn.getRefreshTokenEnc());
        try {
            OAuthTokenResponse refreshed = jiraClient.refreshAccessToken(refreshToken);
            String newRefreshEnc = StringUtils.hasText(refreshed.refreshToken())
                    ? tokenCipher.encrypt(refreshed.refreshToken())
                    : conn.getRefreshTokenEnc();
            String newAccessEnc = tokenCipher.encrypt(refreshed.accessToken());
            conn.updateTokens(newRefreshEnc, newAccessEnc, expiresAt(refreshed.expiresIn(), now), now);
            connectionRepository.save(conn);
            return refreshed.accessToken();
        } catch (JiraClientException e) {
            log.warn("[Jira] 토큰 갱신 실패: connectionId={}, status={}", connectionId, e.statusCode());
            if (e.statusCode() == 400 || e.statusCode() == 401 || e.statusCode() == 403) {
                conn.markExpired(now);
                connectionRepository.save(conn);
                throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
            }
            throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE);
        }
    }

    private ExternalOAuthConnection requireActiveSiteConnection(UUID companyMemberId, String cloudId) {
        ExternalOAuthConnection conn = connectionRepository
                .findByCompanyMemberIdAndProviderAndSiteId(companyMemberId, IntegrationProvider.JIRA, cloudId)
                .orElseThrow(() -> new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED,
                        "접근 권한이 없는 Jira 사이트입니다."));
        if (conn.getConnectionStatus() == IntegrationConnectionStatus.REVOKED) {
            throw new BusinessException(IntegrationErrorCode.CONNECTION_NOT_FOUND);
        }
        if (conn.getConnectionStatus() == IntegrationConnectionStatus.EXPIRED) {
            throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }
        return conn;
    }

    private JiraProjectItem findAccessibleProject(UUID connectionId, String accessToken, String cloudId, String key) {
        List<JiraProjectItem> projects;
        try {
            projects = jiraClient.listProjects(accessToken, cloudId);
        } catch (JiraClientException e) {
            if (e.isAuthError()) {
                projects = jiraClient.listProjects(getValidAccessTokenByConnectionId(connectionId, true), cloudId);
            } else {
                throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE);
            }
        }
        return projects.stream()
                .filter(p -> p.key().equalsIgnoreCase(key.trim()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED,
                        "접근 권한이 없는 Jira 프로젝트입니다."));
    }

    private void requireConfigured() {
        if (properties.jira() == null || !properties.jira().oauthConfigured(properties.tokenKeyBase64())) {
            throw new BusinessException(IntegrationErrorCode.NOT_CONFIGURED);
        }
    }

    private OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    private static OffsetDateTime expiresAt(Long expiresIn, OffsetDateTime now) {
        long seconds = (expiresIn != null && expiresIn > 0) ? expiresIn : 3600L;
        return now.plusSeconds(seconds);
    }

    private static String normalizeUrl(String url) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
