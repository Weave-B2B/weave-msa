package com.weave.mail.client;

import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeRequestUrl;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeTokenRequest;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleRefreshTokenRequest;
import com.google.api.client.googleapis.auth.oauth2.GoogleTokenResponse;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.GenericUrl;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.History;
import com.google.api.services.gmail.model.HistoryMessageAdded;
import com.google.api.services.gmail.model.ListHistoryResponse;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.WatchRequest;
import com.google.api.services.gmail.model.WatchResponse;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.exception.GmailApiException;
import com.weave.mail.exception.GmailHistoryExpiredException;
import com.weave.mail.exception.GmailTokenRevokedException;
import java.io.IOException;
import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Gmail API·Google OAuth 호출을 감싼다 (#111). 토큰·메일 본문은 로그로 남기지 않는다.
 * 호출마다 refresh token으로 access token을 받아 쓴다 (동기화 1회당 1번 갱신).
 */
@Component
@RequiredArgsConstructor
public class GmailApiClient {

    static final List<String> SCOPES = List.of("openid", "email", "https://www.googleapis.com/auth/gmail.readonly");
    private static final String USER = "me";
    private static final String REVOKE_URL = "https://oauth2.googleapis.com/revoke";

    private static final HttpTransport TRANSPORT = new NetHttpTransport();
    private static final JsonFactory JSON = GsonFactory.getDefaultInstance();

    private final GmailProperties properties;

    /** 오프라인 접근(refresh token)과 동의 화면을 강제한 인가 URL. loginHint가 있으면 그 계정을 미리 고른다(재연결) */
    public String authorizationUrl(String state, String loginHint) {
        GoogleAuthorizationCodeRequestUrl url = new GoogleAuthorizationCodeRequestUrl(
                properties.clientId(), properties.redirectUri(), SCOPES)
                .setAccessType("offline")
                .setState(state);
        url.set("prompt", "consent");
        url.set("include_granted_scopes", "true");
        if (loginHint != null && !loginHint.isBlank()) {
            url.set("login_hint", loginHint);
        }
        return url.build();
    }

    /** 인가 코드 → refresh token + 연결한 Gmail 주소 */
    public OAuthGrant exchangeCode(String code) {
        try {
            GoogleTokenResponse response = new GoogleAuthorizationCodeTokenRequest(TRANSPORT, JSON,
                    properties.clientId(), properties.clientSecret(), code, properties.redirectUri()).execute();
            GoogleIdToken.Payload payload = response.parseIdToken().getPayload();
            String email = payload.getEmail();
            boolean verified = Boolean.TRUE.equals(payload.getEmailVerified());
            return new OAuthGrant(response.getRefreshToken(), email, verified);
        } catch (IOException e) {
            throw new GmailApiException("인가 코드 교환 실패", e);
        }
    }

    /** users.watch 등록 (7일 유효). 같은 계정에 다시 호출하면 갱신된다 */
    public WatchResult watch(String refreshToken) {
        WatchRequest request = new WatchRequest()
                .setTopicName(properties.pubsubTopic())
                .setLabelIds(List.of(properties.watchLabel()))
                .setLabelFilterBehavior("include");
        WatchResponse response = call(refreshToken, gmail -> gmail.users().watch(USER, request).execute());
        return new WatchResult(response.getHistoryId().longValue(), Instant.ofEpochMilli(response.getExpiration()));
    }

    public void stopWatch(String refreshToken) {
        call(refreshToken, gmail -> gmail.users().stop(USER).execute());
    }

    /**
     * startHistoryId 이후 추가된 메시지 ID (중복 제거, 발생 순).
     * startHistoryId가 너무 오래되면 Gmail이 404를 주므로 {@link GmailHistoryExpiredException}을 던진다.
     */
    public HistoryResult listAddedMessages(String refreshToken, long startHistoryId) {
        return call(refreshToken, gmail -> {
            Set<String> ids = new LinkedHashSet<>();
            BigInteger latest = BigInteger.valueOf(startHistoryId);
            String pageToken = null;
            try {
                do {
                    ListHistoryResponse page = gmail.users().history().list(USER)
                            .setStartHistoryId(BigInteger.valueOf(startHistoryId))
                            .setHistoryTypes(List.of("messageAdded"))
                            .setLabelId(properties.watchLabel())
                            .setPageToken(pageToken)
                            .execute();
                    if (page.getHistory() != null) {
                        for (History history : page.getHistory()) {
                            if (history.getMessagesAdded() == null) {
                                continue;
                            }
                            for (HistoryMessageAdded added : history.getMessagesAdded()) {
                                ids.add(added.getMessage().getId());
                            }
                        }
                    }
                    if (page.getHistoryId() != null && page.getHistoryId().compareTo(latest) > 0) {
                        latest = page.getHistoryId();
                    }
                    pageToken = page.getNextPageToken();
                } while (pageToken != null);
            } catch (GoogleJsonResponseException e) {
                if (e.getStatusCode() == 404) {
                    throw new GmailHistoryExpiredException("startHistoryId 만료");
                }
                throw e;
            }
            return new HistoryResult(new ArrayList<>(ids), latest.longValue());
        });
    }

    /** 보정 동기화용: 검색어(q)에 맞는 최근 메시지 ID (최대 maxResults) */
    public List<String> searchMessageIds(String refreshToken, String query, long maxResults) {
        return call(refreshToken, gmail -> {
            ListMessagesResponse response = gmail.users().messages().list(USER)
                    .setQ(query)
                    .setLabelIds(List.of(properties.watchLabel()))
                    .setMaxResults(maxResults)
                    .execute();
            List<String> ids = new ArrayList<>();
            if (response.getMessages() != null) {
                response.getMessages().forEach(m -> ids.add(m.getId()));
            }
            return ids;
        });
    }

    /** 메시지 전체(헤더·MIME 본문). 이미 지워진 메시지면 null */
    public Message getMessage(String refreshToken, String messageId) {
        return call(refreshToken, gmail -> {
            try {
                return gmail.users().messages().get(USER, messageId).setFormat("full").execute();
            } catch (GoogleJsonResponseException e) {
                if (e.getStatusCode() == 404) {
                    return null;
                }
                throw e;
            }
        });
    }

    /** 현재 메일함의 최신 historyId (watch 없이 시작점을 잡을 때) */
    public long currentHistoryId(String refreshToken) {
        return call(refreshToken, gmail -> gmail.users().getProfile(USER).execute().getHistoryId().longValue());
    }

    /** 연결 해제 시 Google 쪽 권한도 취소한다. 실패해도 연결 해제는 진행한다 */
    public void revoke(String refreshToken) {
        try {
            GenericUrl url = new GenericUrl(REVOKE_URL);
            url.set("token", refreshToken);
            TRANSPORT.createRequestFactory().buildPostRequest(url, null).execute().disconnect();
        } catch (IOException e) {
            throw new GmailApiException("토큰 취소 실패", e);
        }
    }

    private <T> T call(String refreshToken, GmailCall<T> body) {
        Gmail gmail = gmail(accessToken(refreshToken));
        try {
            return body.apply(gmail);
        } catch (GoogleJsonResponseException e) {
            if (e.getStatusCode() == 401) {
                throw new GmailTokenRevokedException("Gmail 접근 거부(401)");
            }
            throw new GmailApiException("Gmail API 오류 status=" + e.getStatusCode(), e);
        } catch (IOException e) {
            throw new GmailApiException("Gmail API 통신 실패", e);
        }
    }

    private String accessToken(String refreshToken) {
        try {
            return new GoogleRefreshTokenRequest(TRANSPORT, JSON, refreshToken,
                    properties.clientId(), properties.clientSecret()).execute().getAccessToken();
        } catch (TokenResponseException e) {
            if (e.getDetails() != null && "invalid_grant".equals(e.getDetails().getError())) {
                throw new GmailTokenRevokedException("refresh token 폐기(invalid_grant)");
            }
            throw new GmailApiException("access token 갱신 실패", e);
        } catch (IOException e) {
            throw new GmailApiException("access token 갱신 통신 실패", e);
        }
    }

    private Gmail gmail(String accessToken) {
        return new Gmail.Builder(TRANSPORT, JSON,
                request -> request.getHeaders().setAuthorization("Bearer " + accessToken))
                .setApplicationName("weave-backend")
                .build();
    }

    @FunctionalInterface
    private interface GmailCall<T> {
        T apply(Gmail gmail) throws IOException;
    }

    public record OAuthGrant(String refreshToken, String email, boolean emailVerified) {
    }

    public record WatchResult(long historyId, Instant expiresAt) {
    }

    public record HistoryResult(List<String> messageIds, long latestHistoryId) {
    }
}
