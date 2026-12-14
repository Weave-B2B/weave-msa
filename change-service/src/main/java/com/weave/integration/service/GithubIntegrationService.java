package com.weave.integration.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.integration.client.GithubApiClient;
import com.weave.integration.client.GithubApiClient.GithubClientException;
import com.weave.integration.client.GithubApiClient.GithubInstallation;
import com.weave.integration.client.GithubApiClient.GithubRepo;
import com.weave.integration.client.GithubApiClient.GithubUser;
import com.weave.integration.client.GithubApiClient.OAuthTokenResponse;
import com.weave.integration.config.IntegrationProperties;
import com.weave.integration.dto.GithubIntegrationDtos.GithubAuthorizeUrlResponse;
import com.weave.integration.dto.GithubIntegrationDtos.GithubConnectionView;
import com.weave.integration.dto.GithubIntegrationDtos.GithubInstallationView;
import com.weave.integration.dto.GithubIntegrationDtos.GithubRepoTestItem;
import com.weave.integration.dto.GithubIntegrationDtos.GithubRepositoryMappingView;
import com.weave.integration.dto.GithubIntegrationDtos.GithubRepositoryOptionView;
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
import com.weave.run.integration.RunAuthorizationGateway;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * GitHub App User-to-Server OAuth 연결 및 프로젝트별 복수 저장소 매핑 서비스.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GithubIntegrationService {

    public static final String GITHUB_SITE_ID = "github.com";
    private static final String GITHUB_SITE_NAME = "GitHub";
    private static final String GITHUB_SITE_URL = "https://github.com";
    private static final int MAX_REPO_PAGES = 3;
    private static final int REPO_PAGE_SIZE = 100;

    private final IntegrationProperties properties;
    private final GithubApiClient githubClient;
    private final IntegrationTokenCipher cipher;
    private final IntegrationOAuthStateCodec stateCodec;
    private final ExternalOAuthConnectionRepository connectionRepository;
    private final ProjectGithubRepositoryMappingRepository repoMappingRepository;
    private final RunAuthorizationGateway runAuthorizationGateway;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public GithubAuthorizeUrlResponse authorizeUrl(UUID companyMemberId) {
        assertOAuthConfigured();
        String state = stateCodec.issue(companyMemberId, IntegrationProvider.GITHUB);
        String url = githubClient.authorizationUrl(state);
        String installUrl = properties.github() != null ? properties.github().installUrl() : null;
        return new GithubAuthorizeUrlResponse(url, installUrl);
    }

    @Transactional
    public void completeConnection(String code, String state) {
        assertOAuthConfigured();
        if (!StringUtils.hasText(code)) {
            throw new BusinessException(IntegrationErrorCode.OAUTH_CODE_INVALID);
        }
        IntegrationOAuthStateCodec.VerifiedState verified = stateCodec.verify(state, IntegrationProvider.GITHUB);
        UUID memberId = verified.memberId();

        OAuthTokenResponse tokenRes;
        try {
            tokenRes = githubClient.exchangeCode(code);
        } catch (GithubClientException e) {
            throw new BusinessException(IntegrationErrorCode.OAUTH_CODE_INVALID, e.getMessage());
        }

        GithubUser user;
        List<GithubInstallation> installations;
        try {
            user = githubClient.getAuthenticatedUser(tokenRes.accessToken());
            installations = githubClient.listUserInstallations(tokenRes.accessToken());
        } catch (GithubClientException e) {
            throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE, e.getMessage());
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime accessExpiresAt = tokenRes.expiresIn() != null && tokenRes.expiresIn() > 0
                ? now.plusSeconds(tokenRes.expiresIn())
                : null;
        String refreshEnc = StringUtils.hasText(tokenRes.refreshToken())
                ? cipher.encrypt(tokenRes.refreshToken())
                : cipher.encrypt("");
        String accessEnc = cipher.encrypt(tokenRes.accessToken());

        String externalAccountId = String.valueOf(user.id());
        String accountLabel = StringUtils.hasText(user.name())
                ? user.login() + " (" + user.name() + ")"
                : user.login();
        String metadataJson = writeMetadata(user, installations);

        ExternalOAuthConnection existing = connectionRepository
                .findForUpdateByCompanyMemberIdAndProviderAndSiteId(memberId, IntegrationProvider.GITHUB, GITHUB_SITE_ID)
                .orElse(null);

        if (existing == null) {
            connectionRepository.save(ExternalOAuthConnection.connect(
                    memberId,
                    IntegrationProvider.GITHUB,
                    GITHUB_SITE_ID,
                    GITHUB_SITE_NAME,
                    GITHUB_SITE_URL,
                    externalAccountId,
                    accountLabel,
                    refreshEnc,
                    accessEnc,
                    accessExpiresAt,
                    tokenRes.scope(),
                    metadataJson,
                    now
            ));
        } else {
            existing.reconnect(
                    GITHUB_SITE_NAME,
                    GITHUB_SITE_URL,
                    externalAccountId,
                    accountLabel,
                    refreshEnc,
                    accessEnc,
                    accessExpiresAt,
                    tokenRes.scope(),
                    metadataJson,
                    now
            );
            connectionRepository.save(existing);
        }
    }

    @Transactional
    public Optional<GithubConnectionView> getConnection(UUID companyMemberId) {
        List<ExternalOAuthConnection> list = connectionRepository
                .findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(companyMemberId, IntegrationProvider.GITHUB);
        if (list.isEmpty()) {
            return Optional.empty();
        }
        ExternalOAuthConnection conn = list.get(0);
        if (conn.getConnectionStatus() == IntegrationConnectionStatus.REVOKED) {
            return Optional.empty();
        }
        Map<String, Object> meta = readMetadata(conn.getMetadataJson());
        String login = meta.get("login") instanceof String s ? s : conn.getAccountLabel();
        String avatarUrl = meta.get("avatarUrl") instanceof String s ? s : null;
        List<GithubInstallationView> installations = extractInstallations(meta);

        if (conn.isActive()) {
            try {
                String token = getValidAccessTokenByConnectionId(conn.getConnectionId(), false);
                List<GithubInstallation> live = githubClient.listUserInstallations(token);
                installations = live.stream()
                        .map(i -> new GithubInstallationView(
                                i.installationId(), i.accountLogin(), i.accountType(), i.targetType(), i.htmlUrl()))
                        .toList();
            } catch (BusinessException e) {
                if (e.getErrorCode() == IntegrationErrorCode.CONNECTION_EXPIRED) {
                    return Optional.of(toConnectionView(conn, IntegrationConnectionStatus.EXPIRED,
                            login, avatarUrl, installations));
                }
            } catch (GithubClientException e) {
                if (e.isUnauthorized()) {
                    return Optional.of(toConnectionView(conn, IntegrationConnectionStatus.EXPIRED,
                            login, avatarUrl, installations));
                }
            }
        }
        return Optional.of(toConnectionView(conn, conn.getConnectionStatus(), login, avatarUrl, installations));
    }

    @Transactional
    public void disconnect(UUID companyMemberId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        repoMappingRepository.deleteByCompanyMemberId(companyMemberId);
        List<ExternalOAuthConnection> connections = connectionRepository
                .findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(companyMemberId, IntegrationProvider.GITHUB);
        for (ExternalOAuthConnection conn : connections) {
            conn.disconnect(now);
            connectionRepository.save(conn);
        }
    }

    @Transactional
    public List<GithubRepositoryOptionView> listAccessibleRepositories(UUID companyMemberId) {
        ExternalOAuthConnection conn = requireActiveConnection(companyMemberId);
        String token = getValidAccessTokenByConnectionId(conn.getConnectionId(), false);

        try {
            List<GithubInstallation> installations = githubClient.listUserInstallations(token);
            if (installations.isEmpty()) {
                return List.of();
            }
            Map<Long, GithubRepo> deduped = new LinkedHashMap<>();
            for (GithubInstallation inst : installations) {
                for (int page = 1; page <= MAX_REPO_PAGES; page++) {
                    List<GithubRepo> batch = githubClient.listInstallationRepositories(
                            token, inst.installationId(), page, REPO_PAGE_SIZE);
                    for (GithubRepo r : batch) {
                        deduped.putIfAbsent(r.id(), r);
                    }
                    if (batch.size() < REPO_PAGE_SIZE) {
                        break;
                    }
                }
            }
            return deduped.values().stream()
                    .map(r -> new GithubRepositoryOptionView(
                            r.id(),
                            r.owner(),
                            r.name(),
                            r.fullName(),
                            r.htmlUrl(),
                            r.defaultBranch(),
                            r.isPrivate(),
                            r.description(),
                            parseOffsetDateTime(r.updatedAt())
                    ))
                    .toList();
        } catch (GithubClientException e) {
            if (e.isUnauthorized()) {
                conn.markExpired(OffsetDateTime.now(clock));
                connectionRepository.save(conn);
                throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
            }
            throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE, e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<GithubRepositoryMappingView> listMappings(UUID companyMemberId, UUID projectId) {
        List<ProjectGithubRepositoryMapping> rows;
        if (projectId != null) {
            runAuthorizationGateway.assertProjectAccess(companyMemberId, projectId);
            rows = repoMappingRepository.findByProjectIdAndCompanyMemberIdOrderByFullNameAsc(projectId, companyMemberId);
        } else {
            rows = repoMappingRepository.findByCompanyMemberIdOrderByProjectIdAscFullNameAsc(companyMemberId);
        }
        return rows.stream().map(this::toMappingView).toList();
    }

    @Transactional
    public List<GithubRepositoryMappingView> saveMappings(
            UUID companyMemberId,
            UUID projectId,
            SaveGithubMappingsRequest request) {
        runAuthorizationGateway.assertProjectAccess(companyMemberId, projectId);
        ExternalOAuthConnection conn = requireActiveConnection(companyMemberId);
        String token = getValidAccessTokenByConnectionId(conn.getConnectionId(), false);

        List<GithubRepositorySelection> selections = request.repositories() == null
                ? List.of()
                : request.repositories();

        // 접근 가능한 저장소 목록으로 권한 검증 (임의 repoId 주입 차단)
        Map<Long, GithubRepo> accessibleById = fetchAccessibleRepoMap(token, conn);

        OffsetDateTime now = OffsetDateTime.now(clock);
        List<ProjectGithubRepositoryMapping> existing = repoMappingRepository
                .findByProjectIdAndCompanyMemberIdOrderByFullNameAsc(projectId, companyMemberId);
        Map<Long, ProjectGithubRepositoryMapping> existingByRepoId = existing.stream()
                .collect(Collectors.toMap(ProjectGithubRepositoryMapping::getGithubRepoId, Function.identity(), (a, b) -> a));

        Set<Long> requestedIds = new HashSet<>();
        List<ProjectGithubRepositoryMapping> saved = new ArrayList<>();

        for (GithubRepositorySelection sel : selections) {
            if (!requestedIds.add(sel.githubRepoId())) {
                continue;
            }
            GithubRepo verified = accessibleById.get(sel.githubRepoId());
            if (verified == null) {
                throw new BusinessException(IntegrationErrorCode.PROJECT_NOT_ALLOWED,
                        "접근 권한이 없거나 GitHub App이 설치되지 않은 저장소입니다: " + sel.owner() + "/" + sel.repoName());
            }
            ProjectGithubRepositoryMapping row = existingByRepoId.get(sel.githubRepoId());
            if (row == null) {
                row = ProjectGithubRepositoryMapping.create(
                        projectId,
                        companyMemberId,
                        conn,
                        verified.id(),
                        verified.owner(),
                        verified.name(),
                        verified.fullName(),
                        verified.htmlUrl(),
                        verified.defaultBranch(),
                        verified.isPrivate(),
                        now
                );
            } else {
                row.updateMetadata(
                        conn,
                        verified.owner(),
                        verified.name(),
                        verified.fullName(),
                        verified.htmlUrl(),
                        verified.defaultBranch(),
                        verified.isPrivate(),
                        true,
                        now
                );
            }
            saved.add(repoMappingRepository.save(row));
        }

        // 선택 해제된 기존 매핑 삭제
        for (ProjectGithubRepositoryMapping old : existing) {
            if (!requestedIds.contains(old.getGithubRepoId())) {
                repoMappingRepository.delete(old);
            }
        }

        return saved.stream().map(this::toMappingView).toList();
    }

    @Transactional
    public void deleteProjectMappings(UUID companyMemberId, UUID projectId) {
        runAuthorizationGateway.assertProjectAccess(companyMemberId, projectId);
        repoMappingRepository.deleteByProjectIdAndCompanyMemberId(projectId, companyMemberId);
    }

    @Transactional
    public void deleteSingleMapping(UUID companyMemberId, UUID projectId, long githubRepoId) {
        runAuthorizationGateway.assertProjectAccess(companyMemberId, projectId);
        repoMappingRepository.findByProjectIdAndCompanyMemberIdAndGithubRepoId(projectId, companyMemberId, githubRepoId)
                .ifPresent(repoMappingRepository::delete);
    }

    @Transactional
    public GithubTestResultView testMappings(UUID companyMemberId, UUID projectId) {
        runAuthorizationGateway.assertProjectAccess(companyMemberId, projectId);
        List<ProjectGithubRepositoryMapping> mappings = repoMappingRepository
                .findByProjectIdAndCompanyMemberIdAndEnabledTrueOrderByFullNameAsc(projectId, companyMemberId);
        if (mappings.isEmpty()) {
            throw new BusinessException(IntegrationErrorCode.MAPPING_NOT_FOUND,
                    "이 프로젝트에 연결된 GitHub 저장소가 없습니다.");
        }
        ExternalOAuthConnection conn = requireActiveConnection(companyMemberId);
        String token = getValidAccessTokenByConnectionId(conn.getConnectionId(), false);

        OffsetDateTime now = OffsetDateTime.now(clock);
        List<GithubRepoTestItem> items = new ArrayList<>();
        int okCount = 0;

        for (ProjectGithubRepositoryMapping mapping : mappings) {
            try {
                GithubRepo live = githubClient.getRepositoryById(token, mapping.getGithubRepoId());
                if (live == null) {
                    items.add(new GithubRepoTestItem(mapping.getGithubRepoId(), mapping.getFullName(), false,
                            "저장소 정보를 읽을 수 없습니다."));
                    continue;
                }
                mapping.updateMetadata(
                        conn,
                        live.owner(),
                        live.name(),
                        live.fullName(),
                        live.htmlUrl(),
                        live.defaultBranch(),
                        live.isPrivate(),
                        mapping.isEnabled(),
                        now
                );
                repoMappingRepository.save(mapping);
                okCount++;
                items.add(new GithubRepoTestItem(mapping.getGithubRepoId(), live.fullName(), true,
                        "접근 가능 (" + live.defaultBranch() + ")"));
            } catch (GithubClientException e) {
                if (e.isUnauthorized()) {
                    conn.markExpired(now);
                    connectionRepository.save(conn);
                    throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
                }
                items.add(new GithubRepoTestItem(mapping.getGithubRepoId(), mapping.getFullName(), false,
                        e.isNotFound() || e.isForbidden()
                                ? "저장소 접근 권한이 없거나 GitHub App 설치가 해제되었습니다."
                                : e.getMessage()));
            }
        }

        boolean allOk = okCount == mappings.size();
        String msg = allOk
                ? "연결된 GitHub 저장소 " + okCount + "건 모두 정상 조회되었습니다."
                : "총 " + mappings.size() + "건 중 " + okCount + "건만 접근 가능합니다.";
        return new GithubTestResultView(allOk, msg, mappings.size(), okCount, items);
    }

    @Transactional
    public String getValidAccessTokenByConnectionId(UUID connectionId, boolean forceRefresh) {
        ExternalOAuthConnection conn = connectionRepository.findForUpdateByConnectionId(connectionId)
                .orElseThrow(() -> new BusinessException(IntegrationErrorCode.CONNECTION_NOT_FOUND));
        if (!conn.isActive()) {
            throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        boolean expiringSoon = conn.getAccessTokenExpiresAt() != null
                && !conn.getAccessTokenExpiresAt().isAfter(now.plusSeconds(60));

        if (!forceRefresh && !expiringSoon && StringUtils.hasText(conn.getAccessTokenEnc())) {
            return cipher.decrypt(conn.getAccessTokenEnc());
        }

        String refreshToken = StringUtils.hasText(conn.getRefreshTokenEnc())
                ? cipher.decrypt(conn.getRefreshTokenEnc())
                : "";
        if (!StringUtils.hasText(refreshToken)) {
            if (!forceRefresh && StringUtils.hasText(conn.getAccessTokenEnc()) && conn.getAccessTokenExpiresAt() == null) {
                return cipher.decrypt(conn.getAccessTokenEnc());
            }
            conn.markExpired(now);
            connectionRepository.save(conn);
            throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }

        try {
            OAuthTokenResponse refreshed = githubClient.refreshAccessToken(refreshToken);
            String newRefreshEnc = StringUtils.hasText(refreshed.refreshToken())
                    ? cipher.encrypt(refreshed.refreshToken())
                    : conn.getRefreshTokenEnc();
            String newAccessEnc = cipher.encrypt(refreshed.accessToken());
            OffsetDateTime newExpiresAt = refreshed.expiresIn() != null && refreshed.expiresIn() > 0
                    ? now.plusSeconds(refreshed.expiresIn())
                    : null;
            conn.updateTokens(newRefreshEnc, newAccessEnc, newExpiresAt, now);
            connectionRepository.save(conn);
            return refreshed.accessToken();
        } catch (GithubClientException e) {
            log.warn("[GitHub] 토큰 갱신 실패 (connectionId={}, status={})", connectionId, e.getStatusCode());
            conn.markExpired(now);
            connectionRepository.save(conn);
            throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
        }
    }

    private Map<Long, GithubRepo> fetchAccessibleRepoMap(String token, ExternalOAuthConnection conn) {
        try {
            List<GithubInstallation> installations = githubClient.listUserInstallations(token);
            Map<Long, GithubRepo> map = new LinkedHashMap<>();
            for (GithubInstallation inst : installations) {
                for (int page = 1; page <= MAX_REPO_PAGES; page++) {
                    List<GithubRepo> batch = githubClient.listInstallationRepositories(
                            token, inst.installationId(), page, REPO_PAGE_SIZE);
                    for (GithubRepo r : batch) {
                        map.putIfAbsent(r.id(), r);
                    }
                    if (batch.size() < REPO_PAGE_SIZE) {
                        break;
                    }
                }
            }
            return map;
        } catch (GithubClientException e) {
            if (e.isUnauthorized()) {
                conn.markExpired(OffsetDateTime.now(clock));
                connectionRepository.save(conn);
                throw new BusinessException(IntegrationErrorCode.CONNECTION_EXPIRED);
            }
            throw new BusinessException(IntegrationErrorCode.EXTERNAL_UNAVAILABLE, e.getMessage());
        }
    }

    private ExternalOAuthConnection requireActiveConnection(UUID companyMemberId) {
        return connectionRepository
                .findByCompanyMemberIdAndProviderAndSiteId(companyMemberId, IntegrationProvider.GITHUB, GITHUB_SITE_ID)
                .filter(ExternalOAuthConnection::isActive)
                .orElseThrow(() -> new BusinessException(IntegrationErrorCode.CONNECTION_NOT_FOUND));
    }

    private void assertOAuthConfigured() {
        IntegrationProperties.GithubProperties github = properties.github();
        if (github == null || !github.oauthConfigured(properties.tokenKeyBase64())) {
            throw new BusinessException(IntegrationErrorCode.NOT_CONFIGURED,
                    "GitHub 연동 설정이 완료되지 않았습니다.");
        }
    }

    private GithubConnectionView toConnectionView(
            ExternalOAuthConnection conn,
            IntegrationConnectionStatus status,
            String login,
            String avatarUrl,
            List<GithubInstallationView> installations) {
        String appSlug = properties.github() != null ? properties.github().appSlug() : null;
        String installUrl = properties.github() != null ? properties.github().installUrl() : null;
        return new GithubConnectionView(
                conn.getConnectionId(),
                status.name(),
                conn.getExternalAccountId(),
                login,
                conn.getAccountLabel(),
                avatarUrl,
                appSlug,
                installUrl,
                installations != null && !installations.isEmpty(),
                installations == null ? List.of() : installations,
                conn.getCreatedAt(),
                conn.getUpdatedAt()
        );
    }

    private GithubRepositoryMappingView toMappingView(ProjectGithubRepositoryMapping m) {
        return new GithubRepositoryMappingView(
                m.getRepoMappingId(),
                m.getProjectId(),
                m.getGithubRepoId(),
                m.getOwner(),
                m.getRepoName(),
                m.getFullName(),
                m.getRepoUrl(),
                m.getDefaultBranch(),
                m.isPrivate(),
                m.isEnabled(),
                m.getLastVerifiedAt(),
                m.getUpdatedAt()
        );
    }

    private String writeMetadata(GithubUser user, List<GithubInstallation> installations) {
        try {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("login", user.login());
            map.put("avatarUrl", user.avatarUrl());
            map.put("htmlUrl", user.htmlUrl());
            map.put("installations", installations);
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            return "{}";
        }
    }

    private Map<String, Object> readMetadata(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<GithubInstallationView> extractInstallations(Map<String, Object> meta) {
        Object raw = meta.get("installations");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<GithubInstallationView> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                long id = m.get("installationId") instanceof Number n ? n.longValue() : 0L;
                String login = m.get("accountLogin") instanceof String s ? s : "";
                String type = m.get("accountType") instanceof String s ? s : "";
                String target = m.get("targetType") instanceof String s ? s : "";
                String url = m.get("htmlUrl") instanceof String s ? s : "";
                if (id > 0) {
                    out.add(new GithubInstallationView(id, login, type, target, url));
                }
            }
        }
        return out;
    }

    private OffsetDateTime parseOffsetDateTime(String iso) {
        if (!StringUtils.hasText(iso)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(iso);
        } catch (Exception e) {
            return null;
        }
    }
}
