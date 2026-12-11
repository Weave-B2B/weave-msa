package com.weave.integration.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.weave.integration.config.IntegrationProperties;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * GitHub App User-to-Server OAuth 및 GitHub REST API v3 클라이언트.
 * 토큰 원문은 로그로 남기지 않는다.
 */
@Slf4j
@Component
public class GithubApiClient {

    private static final String OAUTH_AUTHORIZE_URL = "https://github.com/login/oauth/authorize";
    private static final String OAUTH_TOKEN_URL = "https://github.com/login/oauth/access_token";
    private static final String API_BASE_URL = "https://api.github.com";
    private static final String API_VERSION = "2022-11-28";

    private final IntegrationProperties properties;
    private final RestClient restClient;

    public GithubApiClient(IntegrationProperties properties) {
        this.properties = properties;
        Duration timeout = properties.github() != null && properties.github().timeout() != null
                ? properties.github().timeout()
                : Duration.ofSeconds(10);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    public String authorizationUrl(String state) {
        IntegrationProperties.GithubProperties github = properties.github();
        return UriComponentsBuilder.fromHttpUrl(OAUTH_AUTHORIZE_URL)
                .queryParam("client_id", github.clientId())
                .queryParam("redirect_uri", github.redirectUri())
                .queryParam("state", state)
                .encode()
                .toUriString();
    }

    public OAuthTokenResponse exchangeCode(String code) {
        IntegrationProperties.GithubProperties github = properties.github();
        Map<String, String> body = Map.of(
                "client_id", github.clientId(),
                "client_secret", github.clientSecret(),
                "code", code,
                "redirect_uri", github.redirectUri()
        );
        return postToken(body);
    }

    public OAuthTokenResponse refreshAccessToken(String refreshToken) {
        IntegrationProperties.GithubProperties github = properties.github();
        Map<String, String> body = Map.of(
                "client_id", github.clientId(),
                "client_secret", github.clientSecret(),
                "grant_type", "refresh_token",
                "refresh_token", refreshToken
        );
        return postToken(body);
    }

    private OAuthTokenResponse postToken(Map<String, String> body) {
        try {
            OAuthTokenResponse res = restClient.post()
                    .uri(OAUTH_TOKEN_URL)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(OAuthTokenResponse.class);
            if (res == null || !StringUtils.hasText(res.accessToken())) {
                String msg = res != null && StringUtils.hasText(res.errorDescription())
                        ? res.errorDescription()
                        : "GitHub OAuth 토큰 응답이 비어 있습니다.";
                throw new GithubClientException(400, msg, false);
            }
            return res;
        } catch (RestClientResponseException e) {
            throw toClientException("OAuth token", e);
        }
    }

    public GithubUser getAuthenticatedUser(String accessToken) {
        return get(accessToken, API_BASE_URL + "/user", GithubUser.class);
    }

    public List<GithubInstallation> listUserInstallations(String accessToken) {
        JsonNode root = get(accessToken, API_BASE_URL + "/user/installations?per_page=100", JsonNode.class);
        List<GithubInstallation> out = new ArrayList<>();
        if (root != null && root.has("installations") && root.get("installations").isArray()) {
            for (JsonNode n : root.get("installations")) {
                JsonNode account = n.path("account");
                out.add(new GithubInstallation(
                        n.path("id").asLong(0),
                        account.path("login").asText(""),
                        account.path("type").asText(""),
                        n.path("target_type").asText(""),
                        n.path("html_url").asText("")
                ));
            }
        }
        return out;
    }

    public List<GithubRepo> listInstallationRepositories(String accessToken, long installationId, int page, int perPage) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/user/installations/{installationId}/repositories")
                .queryParam("per_page", Math.min(Math.max(perPage, 1), 100))
                .queryParam("page", Math.max(page, 1))
                .buildAndExpand(installationId)
                .toUriString();
        JsonNode root = get(accessToken, url, JsonNode.class);
        return parseRepositories(root != null ? root.get("repositories") : null);
    }

    public List<GithubRepo> listUserRepositories(String accessToken, int page, int perPage) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/user/repos")
                .queryParam("per_page", Math.min(Math.max(perPage, 1), 100))
                .queryParam("page", Math.max(page, 1))
                .queryParam("sort", "updated")
                .queryParam("affiliation", "owner,collaborator,organization_member")
                .toUriString();
        JsonNode root = get(accessToken, url, JsonNode.class);
        return parseRepositories(root);
    }

    public GithubRepo getRepository(String accessToken, String owner, String repo) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/repos/{owner}/{repo}")
                .buildAndExpand(owner, repo)
                .toUriString();
        JsonNode n = get(accessToken, url, JsonNode.class);
        return parseRepository(n);
    }

    public GithubRepo getRepositoryById(String accessToken, long repoId) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/repositories/{repoId}")
                .buildAndExpand(repoId)
                .toUriString();
        JsonNode n = get(accessToken, url, JsonNode.class);
        return parseRepository(n);
    }

    public JsonNode searchPullRequests(String accessToken, String q, int page, int perPage) {
        URI uri = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/search/issues")
                .queryParam("q", q)
                .queryParam("sort", "updated")
                .queryParam("order", "desc")
                .queryParam("per_page", Math.min(Math.max(perPage, 1), 100))
                .queryParam("page", Math.max(page, 1))
                .encode()
                .build()
                .toUri();
        return getUri(accessToken, uri, JsonNode.class);
    }

    public JsonNode listRepositoryPullRequests(
            String accessToken, String owner, String repo, String state, int page, int perPage) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/repos/{owner}/{repo}/pulls")
                .queryParam("state", StringUtils.hasText(state) ? state : "all")
                .queryParam("sort", "updated")
                .queryParam("direction", "desc")
                .queryParam("per_page", Math.min(Math.max(perPage, 1), 100))
                .queryParam("page", Math.max(page, 1))
                .buildAndExpand(owner, repo)
                .toUriString();
        return get(accessToken, url, JsonNode.class);
    }

    public JsonNode getPullRequest(String accessToken, String owner, String repo, int pullNumber) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/repos/{owner}/{repo}/pulls/{pullNumber}")
                .buildAndExpand(owner, repo, pullNumber)
                .toUriString();
        return get(accessToken, url, JsonNode.class);
    }

    public JsonNode listPullRequestCommits(
            String accessToken, String owner, String repo, int pullNumber, int page, int perPage) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/repos/{owner}/{repo}/pulls/{pullNumber}/commits")
                .queryParam("per_page", Math.min(Math.max(perPage, 1), 100))
                .queryParam("page", Math.max(page, 1))
                .buildAndExpand(owner, repo, pullNumber)
                .toUriString();
        return get(accessToken, url, JsonNode.class);
    }

    public JsonNode listPullRequestFiles(
            String accessToken, String owner, String repo, int pullNumber, int page, int perPage) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/repos/{owner}/{repo}/pulls/{pullNumber}/files")
                .queryParam("per_page", Math.min(Math.max(perPage, 1), 100))
                .queryParam("page", Math.max(page, 1))
                .buildAndExpand(owner, repo, pullNumber)
                .toUriString();
        return get(accessToken, url, JsonNode.class);
    }

    public JsonNode listPullRequestReviews(
            String accessToken, String owner, String repo, int pullNumber, int page, int perPage) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/repos/{owner}/{repo}/pulls/{pullNumber}/reviews")
                .queryParam("per_page", Math.min(Math.max(perPage, 1), 100))
                .queryParam("page", Math.max(page, 1))
                .buildAndExpand(owner, repo, pullNumber)
                .toUriString();
        return get(accessToken, url, JsonNode.class);
    }

    public JsonNode listRepositoryCommits(
            String accessToken,
            String owner,
            String repo,
            String branch,
            String author,
            String since,
            String until,
            int page,
            int perPage) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromHttpUrl(API_BASE_URL + "/repos/{owner}/{repo}/commits")
                .queryParam("per_page", Math.min(Math.max(perPage, 1), 100))
                .queryParam("page", Math.max(page, 1));
        if (StringUtils.hasText(branch)) {
            builder.queryParam("sha", branch);
        }
        if (StringUtils.hasText(author)) {
            builder.queryParam("author", author);
        }
        if (StringUtils.hasText(since)) {
            builder.queryParam("since", since);
        }
        if (StringUtils.hasText(until)) {
            builder.queryParam("until", until);
        }
        String url = builder.buildAndExpand(owner, repo).toUriString();
        return get(accessToken, url, JsonNode.class);
    }

    public JsonNode getCommit(String accessToken, String owner, String repo, String sha) {
        String url = UriComponentsBuilder.fromHttpUrl(API_BASE_URL + "/repos/{owner}/{repo}/commits/{sha}")
                .buildAndExpand(owner, repo, sha)
                .toUriString();
        return get(accessToken, url, JsonNode.class);
    }

    private <T> T get(String accessToken, String url, Class<T> responseType) {
        return getUri(accessToken, URI.create(url), responseType);
    }

    private <T> T getUri(String accessToken, URI uri, Class<T> responseType) {
        try {
            return restClient.get()
                    .uri(uri)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .header(HttpHeaders.ACCEPT, "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", API_VERSION)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException e) {
            throw toClientException("GET " + sanitizeUrl(uri.toString()), e);
        }
    }

    private GithubClientException toClientException(String op, RestClientResponseException e) {
        int code = e.getStatusCode().value();
        HttpHeaders headers = e.getResponseHeaders();
        String remaining = headers != null ? headers.getFirst("X-RateLimit-Remaining") : null;
        boolean rateLimited = code == 429 || (code == 403 && "0".equals(remaining));
        log.warn("[GitHub] API 오류 ({}): status={} rateLimited={}", op, code, rateLimited);
        String msg = rateLimited
                ? "GitHub API 호출 한도를 초과했습니다. 잠시 후 다시 시도해 주세요."
                : "GitHub API 호출 실패 (HTTP " + code + ")";
        return new GithubClientException(code, msg, rateLimited);
    }

    private String sanitizeUrl(String url) {
        int q = url.indexOf('?');
        return q > 0 ? url.substring(0, q) : url;
    }

    private List<GithubRepo> parseRepositories(JsonNode arr) {
        List<GithubRepo> out = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                GithubRepo r = parseRepository(n);
                if (r != null) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    private GithubRepo parseRepository(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull() || n.path("id").asLong(0) <= 0) {
            return null;
        }
        String ownerLogin = n.path("owner").path("login").asText("");
        String name = n.path("name").asText("");
        String fullName = n.path("full_name").asText(ownerLogin.isEmpty() ? name : ownerLogin + "/" + name);
        return new GithubRepo(
                n.path("id").asLong(),
                ownerLogin,
                name,
                fullName,
                n.path("html_url").asText(""),
                n.path("default_branch").asText("main"),
                n.path("private").asBoolean(false),
                n.path("description").isNull() ? null : n.path("description").asText(null),
                n.path("updated_at").isNull() ? null : n.path("updated_at").asText(null)
        );
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OAuthTokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") Long expiresIn,
            @JsonProperty("refresh_token") String refreshToken,
            @JsonProperty("refresh_token_expires_in") Long refreshTokenExpiresIn,
            @JsonProperty("token_type") String tokenType,
            String scope,
            String error,
            @JsonProperty("error_description") String errorDescription
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GithubUser(
            long id,
            String login,
            String name,
            @JsonProperty("avatar_url") String avatarUrl,
            @JsonProperty("html_url") String htmlUrl
    ) {
    }

    public record GithubInstallation(
            long installationId,
            String accountLogin,
            String accountType,
            String targetType,
            String htmlUrl
    ) {
    }

    public record GithubRepo(
            long id,
            String owner,
            String name,
            String fullName,
            String htmlUrl,
            String defaultBranch,
            boolean isPrivate,
            String description,
            String updatedAt
    ) {
    }

    public static class GithubClientException extends RuntimeException {
        private final int statusCode;
        private final boolean rateLimited;

        public GithubClientException(int statusCode, String message, boolean rateLimited) {
            super(message);
            this.statusCode = statusCode;
            this.rateLimited = rateLimited;
        }

        public int getStatusCode() {
            return statusCode;
        }

        public boolean isUnauthorized() {
            return statusCode == 401;
        }

        public boolean isForbidden() {
            return statusCode == 403;
        }

        public boolean isNotFound() {
            return statusCode == 404;
        }

        public boolean isRateLimited() {
            return rateLimited;
        }
    }
}
