package com.weave.mail.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

/**
 * Gmail 자동 수집 설정 (app.gmail, #111).
 *
 * @param enabled             false(기본)면 연결·수집 API가 GMAIL_NOT_CONFIGURED로 거절한다
 * @param clientId            OAuth 웹 클라이언트 ID (로그인과 같은 클라이언트를 써도 된다)
 * @param clientSecret        OAuth 클라이언트 secret. 코드 교환과 토큰 갱신에 필요
 * @param redirectUri         Google이 인가 코드를 돌려줄 백엔드 콜백 주소 (…/api/v1/mail/gmail/callback)
 * @param frontendRedirectUrl 콜백 처리 후 사용자를 돌려보낼 프론트 화면 주소
 * @param pubsubTopic         users.watch 대상 토픽 (projects/{project}/topics/{topic}). 비우면 watch를 등록하지 않는다
 * @param pushAudience        Pub/Sub push OIDC 토큰의 audience. 웹훅 검증에 쓴다
 * @param pushServiceAccount  Pub/Sub push 구독에 설정한 서비스 계정 이메일. 웹훅 검증에 쓴다
 * @param tokenKeyBase64      refresh token 암호화 키 (AES-256, 32바이트를 Base64로)
 * @param watchLabel          watch할 라벨. 기본 INBOX
 * @param refreshTokenTtlDays refresh token 유효 일수. OAuth 앱이 Testing 상태면 7, 정식 게시 후에는 비운다(만료 안내 끔)
 */
@ConfigurationProperties(prefix = "app.gmail")
public record GmailProperties(
        @DefaultValue("false") boolean enabled,
        String clientId,
        String clientSecret,
        String redirectUri,
        String frontendRedirectUrl,
        String pubsubTopic,
        String pushAudience,
        String pushServiceAccount,
        String tokenKeyBase64,
        @DefaultValue("INBOX") String watchLabel,
        Integer refreshTokenTtlDays
) {

    /** OAuth 연결에 필요한 값이 모두 있는지 */
    public boolean oauthConfigured() {
        return enabled
                && StringUtils.hasText(clientId)
                && StringUtils.hasText(clientSecret)
                && StringUtils.hasText(redirectUri)
                && StringUtils.hasText(tokenKeyBase64);
    }

    /** Pub/Sub watch를 등록할 수 있는지 (로컬은 토픽 없이 수동 동기화만 쓸 수 있다) */
    public boolean watchConfigured() {
        return StringUtils.hasText(pubsubTopic);
    }
}
