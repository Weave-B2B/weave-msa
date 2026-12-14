package com.weave.integration.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.weave.integration.config.IntegrationProperties;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Atlassian OAuth 2.0 (3LO) 및 Jira Cloud REST API v3 클라이언트.
 * 토큰 원문은 로그로 남기지 않는다.
 */
@Slf4j
@Component
public class JiraCloudClient {

    private static final String AUTH_URL = "https://auth.atlassian.com/authorize";
    private static final String TOKEN_URL = "https://auth.atlassian.com/oauth/token";
    private static final String ACCESSIBLE_RESOURCES_URL = "https://api.atlassian.com/oauth/token/accessible-resources";
    private static final String JIRA_EX_BASE_URL = "https://api.atlassian.com/ex/jira";

    private final IntegrationProperties properties;
    private final RestClient restClient;

    public JiraCloudClient(IntegrationProperties properties) {
        this.properties = properties;
        Duration timeout = properties.jira() != null && properties.jira().timeout() != null
                ? properties.jira().timeout()
                : Duration.ofSeconds(10);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    public String authorizationUrl(String state) {
        IntegrationProperties.JiraProperties jira = properties.jira();
        return UriComponentsBuilder.fromHttpUrl(AUTH_URL)
                .queryParam("audience", "api.atlassian.com")
                .queryParam("client_id", jira.clientId())
                .queryParam("scope", jira.scopes())
                .queryParam("redirect_uri", jira.redirectUri())
                .queryParam("state", state)
                .queryParam("response_type", "code")
                .queryParam("prompt", "consent")
                .encode()
                .toUriString();
    }

    public OAuthTokenResponse exchangeCode(String code) {
        IntegrationProperties.JiraProperties jira = properties.jira();
        Map<String, String> body = Map.of(
                "grant_type", "authorization_code",
                "client_id", jira.clientId(),
                "client_secret", jira.clientSecret(),
                "code", code,
                "redirect_uri", jira.redirectUri()
        );
        return postToken(body);
    }

    public OAuthTokenResponse refreshAccessToken(String refreshToken) {
        IntegrationProperties.JiraProperties jira = properties.jira();
        Map<String, String> body = Map.of(
                "grant_type", "refresh_token",
                "client_id", jira.clientId(),
                "client_secret", jira.clientSecret(),
                "refresh_token", refreshToken
        );
        return postToken(body);
    }

    private OAuthTokenResponse postToken(Map<String, String> body) {
        try {
            OAuthTokenResponse response = restClient.post()
                    .uri(TOKEN_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(OAuthTokenResponse.class);
            if (response == null || !StringUtils.hasText(response.accessToken())) {
                throw new JiraClientException(502, "Atlassian OAuth 토큰 응답이 비어 있습니다.");
            }
            return response;
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Atlassian OAuth 토큰 요청 실패: " + e.getStatusCode().value(), e);
        } catch (JiraClientException e) {
            throw e;
        } catch (Exception e) {
            throw new JiraClientException(502, "Atlassian OAuth 서버 통신 실패", e);
        }
    }

    public List<AccessibleResource> getAccessibleResources(String accessToken) {
        try {
            List<AccessibleResource> result = restClient.get()
                    .uri(ACCESSIBLE_RESOURCES_URL)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return result == null ? List.of() : result;
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira 사이트 목록 조회 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira 사이트 목록 통신 실패", e);
        }
    }

    public JiraMyself getMyself(String accessToken, String cloudId) {
        try {
            return restClient.get()
                    .uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/myself", cloudId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JiraMyself.class);
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira 사용자 정보 조회 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira 사용자 정보 통신 실패", e);
        }
    }

    /** 사이트의 필드 목록 (시작일처럼 사이트마다 ID가 다른 사용자 정의 필드를 찾을 때 쓴다) */
    public List<JsonNode> getFields(String accessToken, String cloudId) {
        try {
            List<JsonNode> result = restClient.get()
                    .uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/field", cloudId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return result == null ? List.of() : result;
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira 필드 목록 조회 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira 필드 목록 통신 실패", e);
        }
    }

    public List<JiraProjectItem> listProjects(String accessToken, String cloudId) {
        try {
            JiraProjectSearchResponse response = restClient.get()
                    .uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/project/search?maxResults=100&orderBy=name", cloudId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JiraProjectSearchResponse.class);
            return response == null || response.values() == null ? List.of() : response.values();
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira 프로젝트 목록 조회 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira 프로젝트 목록 통신 실패", e);
        }
    }

    public List<JsonNode> searchJql(String accessToken, String cloudId, String jql, List<String> fields, int maxResults) {
        try {
            JsonNode body = restClient.post()
                    .uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/search/jql", cloudId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(Map.of("jql", jql, "fields", fields, "maxResults", maxResults))
                    .retrieve()
                    .body(JsonNode.class);
            if (body == null || !body.has("issues") || !body.get("issues").isArray()) {
                return List.of();
            }
            List<JsonNode> items = new ArrayList<>();
            body.get("issues").forEach(items::add);
            return items;
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira 이슈 검색 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira 이슈 검색 통신 실패", e);
        }
    }

    public record SearchPage(List<JsonNode> issues, String nextPageToken) {}

    public SearchPage searchPage(String token, String cloudId, String jql, List<String> fields, String cursor) {
        try {
            var payload = new java.util.LinkedHashMap<String, Object>();
            payload.put("jql", jql); payload.put("fields", fields); payload.put("maxResults", 50);
            if (StringUtils.hasText(cursor)) payload.put("nextPageToken", cursor);
            JsonNode body = restClient.post().uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/search/jql", cloudId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON).body(payload).retrieve().body(JsonNode.class);
            if (body == null || !body.path("issues").isArray()) throw new JiraClientException(502, "Jira 업무 응답 형식이 올바르지 않습니다.");
            List<JsonNode> issues = new ArrayList<>(); body.path("issues").forEach(issues::add);
            String next = body.path("isLast").asBoolean(false) ? null : body.path("nextPageToken").asText(null);
            if (body.has("isLast") && !body.path("isLast").asBoolean() && !StringUtils.hasText(next)) throw new JiraClientException(502, "Jira 업무 페이지 정보가 누락되었습니다.");
            return new SearchPage(issues, StringUtils.hasText(next) ? next : null);
        } catch (JiraClientException e) { throw e;
        } catch (RestClientResponseException e) { throw new JiraClientException(e.getStatusCode().value(), "Jira 업무 조회 실패", e);
        } catch (Exception e) { throw new JiraClientException(502, "Jira 업무 조회 통신 실패", e); }
    }

    public JsonNode getIssue(String accessToken, String cloudId, String issueKey, List<String> fields) {
        try {
            String fieldsParam = String.join(",", fields);
            return restClient.get()
                    .uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/issue/{issueKey}?fields={fields}",
                            cloudId, issueKey, fieldsParam)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira 이슈 상세 조회 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira 이슈 상세 통신 실패", e);
        }
    }

    public List<JsonNode> getProjectComponents(String accessToken, String cloudId, String projectKey) {
        try {
            List<JsonNode> result = restClient.get()
                    .uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/project/{projectKey}/components",
                            cloudId, projectKey)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return result == null ? List.of() : result;
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira 컴포넌트 조회 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira 컴포넌트 통신 실패", e);
        }
    }

    public JsonNode getIssueWorklogs(String accessToken, String cloudId, String issueKey, int startAt, int maxResults) {
        try {
            return restClient.get()
                    .uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/issue/{issueKey}/worklog?startAt={startAt}&maxResults={maxResults}",
                            cloudId, issueKey, startAt, maxResults)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira Worklog 조회 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira Worklog 통신 실패", e);
        }
    }

    public JsonNode getIssueChangelog(String accessToken, String cloudId, String issueKey, int startAt, int maxResults) {
        try {
            return restClient.get()
                    .uri(JIRA_EX_BASE_URL + "/{cloudId}/rest/api/3/issue/{issueKey}/changelog?startAt={startAt}&maxResults={maxResults}",
                            cloudId, issueKey, startAt, maxResults)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new JiraClientException(e.getStatusCode().value(), "Jira Changelog 조회 실패", e);
        } catch (Exception e) {
            throw new JiraClientException(502, "Jira Changelog 통신 실패", e);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OAuthTokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("refresh_token") String refreshToken,
            @JsonProperty("expires_in") Long expiresIn,
            @JsonProperty("scope") String scope,
            @JsonProperty("token_type") String tokenType
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AccessibleResource(
            String id,
            String name,
            String url,
            List<String> scopes,
            String avatarUrl
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JiraMyself(
            String accountId,
            String emailAddress,
            String displayName
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JiraProjectSearchResponse(
            List<JiraProjectItem> values
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JiraProjectItem(
            String id,
            String key,
            String name,
            String projectTypeKey
    ) {}

    public static class JiraClientException extends RuntimeException {
        private final int statusCode;

        public JiraClientException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }

        public JiraClientException(int statusCode, String message, Throwable cause) {
            super(message, cause);
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }

        public boolean isAuthError() {
            return statusCode == 401 || statusCode == 403;
        }

        public boolean isNotFound() {
            return statusCode == 404;
        }
    }
}
