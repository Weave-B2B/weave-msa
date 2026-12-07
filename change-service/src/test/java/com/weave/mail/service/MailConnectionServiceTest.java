package com.weave.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.client.GmailApiClient.OAuthGrant;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.repository.MailSenderRuleRepository;
import com.weave.mail.dispatch.MailReconnectedEvent;
import com.weave.mail.entity.MailConnectionStatus;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

class MailConnectionServiceTest {

    private final MailConnectionRepository connections = mock(MailConnectionRepository.class);
    private final MailSenderRuleRepository rules = mock(MailSenderRuleRepository.class);
    private final GmailApiClient gmail = mock(GmailApiClient.class);
    private final GmailProperties properties = mock(GmailProperties.class);
    private final TokenCipher cipher = mock(TokenCipher.class);
    private final OAuthStateCodec stateCodec = mock(OAuthStateCodec.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final OffsetDateTime now = OffsetDateTime.parse("2026-11-24T09:00:00Z");
    private final MailMembershipGuard guard = mock(MailMembershipGuard.class);
    @BeforeEach void activeMember() { when(guard.allow(any())).thenReturn(true); }
    private final MailConnectionService service = new MailConnectionService(
            connections, rules, gmail, properties, cipher, stateCodec, Clock.fixed(now.toInstant(), ZoneOffset.UTC), guard, events);

    private final UUID me = UUID.randomUUID();
    private final MailConnection other = MailConnection.connect(UUID.randomUUID(), "pm@weave.io", "old", OffsetDateTime.now(ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(properties.oauthConfigured()).thenReturn(true);
        when(properties.refreshTokenTtlDays()).thenReturn(null);
        when(stateCodec.verifyRequest("state")).thenReturn(new OAuthStateCodec.VerifiedState(me, null));
        when(gmail.exchangeCode("code")).thenReturn(new OAuthGrant("rt", "PM@weave.io", true,
                Set.of(GmailApiClient.READ_SCOPE)));
        when(cipher.encrypt("rt")).thenReturn("enc");
        when(connections.findByEmailAddress("pm@weave.io")).thenReturn(Optional.of(other));
        when(connections.findByCompanyMemberId(me)).thenReturn(Optional.empty());
        when(connections.findForUpdateByCompanyMemberId(me)).thenReturn(Optional.empty());
        when(connections.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void 다른_구성원이_사용_중인_Gmail은_연결할_수_없다() {
        assertThatThrownBy(() -> service.completeConnection("code", "state"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(MailErrorCode.CONNECTION_OWNED_BY_OTHER);
        verify(connections, never()).delete(any());
    }

    @Test
    void 다른_구성원이_해제한_Gmail은_그_연결을_지우고_새로_연결한다() {
        other.revoke(OffsetDateTime.now(ZoneOffset.UTC));
        when(rules.findAllByMailConnection_MailConnectionIdOrderByCreatedAtAsc(any())).thenReturn(List.of());

        var view = service.completeConnection("code", "state");

        verify(connections).delete(other);
        verify(connections).flush();
        assertThat(view.emailAddress()).isEqualTo("pm@weave.io");
        assertThat(view.connectionStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void 만료된_다른_구성원의_Gmail은_넘겨받을_수_없다() {
        other.expire(OffsetDateTime.now(ZoneOffset.UTC));

        assertThatThrownBy(() -> service.completeConnection("code", "state"))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(MailErrorCode.CONNECTION_OWNED_BY_OTHER);
        verify(connections, never()).delete(any());
    }

    @Test
    void 만료된_내_Gmail을_재연결하면_끊긴_기간을_보완_수집한다() {
        MailConnection mine = MailConnection.connect(me, "pm@weave.io", "old", now.minusDays(9));
        mine.synced(10L, now.minusDays(3).minusHours(5));
        mine.expire(now.minusDays(2));
        ReflectionTestUtils.setField(mine, "mailConnectionId", UUID.randomUUID());
        when(connections.findByEmailAddress("pm@weave.io")).thenReturn(Optional.of(mine));
        when(connections.findForUpdateByCompanyMemberId(me)).thenReturn(Optional.of(mine));

        var view = service.completeConnection("code", "state");

        assertThat(view.connectionStatus()).isEqualTo("ACTIVE");
        assertThat(mine.getTokenIssuedAt()).isEqualTo(now);
        verify(events).publishEvent(eq(new MailReconnectedEvent(mine.getMailConnectionId(), 4)));
    }

    @Test
    void 직접_해제했던_Gmail을_다시_연결하면_보완_수집하지_않는다() {
        MailConnection mine = MailConnection.connect(me, "pm@weave.io", "old", now.minusDays(9));
        mine.revoke(now.minusDays(2));
        when(connections.findByEmailAddress("pm@weave.io")).thenReturn(Optional.of(mine));
        when(connections.findForUpdateByCompanyMemberId(me)).thenReturn(Optional.of(mine));

        service.completeConnection("code", "state");

        verify(events, never()).publishEvent(any(Object.class));
    }

    private MailConnection composeConnection() {
        MailConnection mine = MailConnection.connect(me, "pm@weave.io", "old", now.minusDays(3));
        ReflectionTestUtils.setField(mine, "mailConnectionId", UUID.randomUUID());
        mine.synced(42L, now.minusHours(1));
        mine.watchRegistered(42L, now.plusDays(2), now.minusHours(1));
        when(connections.findForUpdateByCompanyMemberId(me)).thenReturn(Optional.of(mine));
        when(connections.findByCompanyMemberId(me)).thenReturn(Optional.of(mine));
        when(stateCodec.verifyRequest("compose-state"))
                .thenReturn(new OAuthStateCodec.VerifiedState(me, mine.getMailConnectionId()));
        when(gmail.exchangeCode("code")).thenReturn(new OAuthGrant("rt", "pm@weave.io", true,
                Set.of(GmailApiClient.READ_SCOPE, GmailApiClient.COMPOSE_SCOPE)));
        when(cipher.decrypt("old")).thenReturn("old-rt");
        return mine;
    }

    @Test
    void 활성_연결의_초안_권한은_기존_수집_연결을_유지하며_요청한다() {
        MailConnection mine = composeConnection();
        when(stateCodec.issueCompose(me, mine.getMailConnectionId())).thenReturn("compose-state");
        service.authorizeComposeUrl(me);
        verify(gmail).authorizationUrl("compose-state", "pm@weave.io", true);
        verify(gmail, never()).exchangeCode(any());
        assertThat(mine.canCompose()).isFalse();
    }

    @Test
    void 신규_연결은_읽기와_초안_권한을_함께_요청한다() {
        when(stateCodec.issue(me)).thenReturn("new-state");
        service.authorizeUrl(me);
        verify(gmail).authorizationUrl("new-state", null, true);
    }

    @Test
    void 신규_연결에서_두_권한과_토큰을_검증하면_초안_권한을_저장한다() {
        other.revoke(now);
        when(gmail.exchangeCode("code")).thenReturn(new OAuthGrant("rt", "PM@weave.io", true,
                Set.of(GmailApiClient.READ_SCOPE, GmailApiClient.COMPOSE_SCOPE)));
        when(gmail.verifyComposeToken("rt", "pm@weave.io")).thenReturn(true);
        assertThat(service.completeConnection("code", "state").canCompose()).isTrue();
    }

    @Test
    void 신규_연결에서_읽기만_허용하면_초안_권한은_설정하지_않는다() {
        other.revoke(now);
        assertThat(service.completeConnection("code", "state").canCompose()).isFalse();
        verify(gmail, never()).verifyComposeToken(any(), any());
    }

    @Test
    void 재연결에서_초안_토큰_검증이_실패하면_기존_토큰과_수집_기록을_유지한다() {
        MailConnection mine = composeConnection();
        mine.expire(now.minusDays(1));
        when(gmail.verifyComposeToken("rt", "pm@weave.io")).thenReturn(false);
        assertThatThrownBy(() -> service.completeConnection("code", "state"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(MailErrorCode.OAUTH_SCOPE_UPGRADE_FAILED));
        assertThat(mine.getRefreshTokenEnc()).isEqualTo("old");
        assertThat(mine.getLastHistoryId()).isEqualTo(42L);
        assertThat(mine.getConnectionStatus()).isEqualTo(MailConnectionStatus.EXPIRED);
        verify(connections, never()).save(any());
    }

    @Test
    void 활성_연결의_공통_버튼은_추가_권한_흐름으로_연결한다() {
        MailConnection mine = composeConnection();
        when(stateCodec.issueCompose(me, mine.getMailConnectionId())).thenReturn("compose-state");
        service.authorizeUrl(me);
        verify(gmail).authorizationUrl("compose-state", "pm@weave.io", true);
    }

    @Test
    void 추가_권한_검증_성공시_토큰만_갱신하고_수집_위치를_보존한다() {
        MailConnection mine = composeConnection();
        when(gmail.verifyComposeToken("rt", "pm@weave.io")).thenReturn(true);

        var view = service.completeConnection("code", "compose-state");

        assertThat(view.canCompose()).isTrue();
        assertThat(mine.getRefreshTokenEnc()).isEqualTo("enc");
        assertThat(mine.getLastHistoryId()).isEqualTo(42L);
        assertThat(mine.getLastSyncedAt()).isEqualTo(now.minusHours(1));
        assertThat(mine.getWatchExpiresAt()).isEqualTo(now.plusDays(2));
        assertThat(mine.getTokenIssuedAt()).isEqualTo(now);
        verify(gmail, never()).watch(any());
        verify(events, never()).publishEvent(any(Object.class));
        verify(rules, never()).deleteAll(any());
    }

    @Test
    void 읽기_또는_초안_권한을_일부만_동의하면_기존_연결을_보존한다() {
        MailConnection mine = composeConnection();
        for (String scope : Set.of(GmailApiClient.READ_SCOPE, GmailApiClient.COMPOSE_SCOPE)) {
            when(gmail.exchangeCode("code")).thenReturn(new OAuthGrant("rt", "pm@weave.io", true, Set.of(scope)));
            assertUpgradeFailed();
        }
        assertThat(mine.getRefreshTokenEnc()).isEqualTo("old");
        assertThat(mine.canCompose()).isFalse();
        assertThat(mine.getLastHistoryId()).isEqualTo(42L);
        assertThat(mine.isActive()).isTrue();
        verify(gmail, never()).verifyComposeToken(any(), any());
    }

    @Test
    void 다른_Gmail_계정으로_추가_동의하면_교체하지_않는다() {
        MailConnection mine = composeConnection();
        when(gmail.exchangeCode("code")).thenReturn(new OAuthGrant("rt", "different@weave.io", true,
                Set.of(GmailApiClient.READ_SCOPE, GmailApiClient.COMPOSE_SCOPE)));
        assertUpgradeFailed();
        assertThat(mine.getRefreshTokenEnc()).isEqualTo("old");
        assertThat(mine.getEmailAddress()).isEqualTo("pm@weave.io");
    }

    @Test
    void 토큰_갱신_또는_권한_검증_실패시_기존_토큰을_보존한다() {
        MailConnection mine = composeConnection();
        when(gmail.verifyComposeToken("rt", "pm@weave.io")).thenReturn(false)
                .thenThrow(new com.weave.mail.exception.GmailTokenRevokedException("invalid_grant"));
        assertUpgradeFailed();
        assertUpgradeFailed();
        assertThat(mine.getRefreshTokenEnc()).isEqualTo("old");
        assertThat(mine.isActive()).isTrue();
        assertThat(mine.getLastHistoryId()).isEqualTo(42L);
    }

    @Test
    void refresh_token_누락시_기존_연결을_보존한다() {
        MailConnection mine = composeConnection();
        when(gmail.exchangeCode("code")).thenReturn(new OAuthGrant(null, "pm@weave.io", true,
                Set.of(GmailApiClient.READ_SCOPE, GmailApiClient.COMPOSE_SCOPE)));
        assertUpgradeFailed();
        assertThat(mine.getRefreshTokenEnc()).isEqualTo("old");
        assertThat(mine.canCompose()).isFalse();
    }

    @Test
    void 같은_refresh_token을_받으면_발급_시각을_유지한다() {
        MailConnection mine = composeConnection();
        when(cipher.decrypt("old")).thenReturn("rt");
        when(gmail.verifyComposeToken("rt", "pm@weave.io")).thenReturn(true);

        assertThat(service.completeConnection("code", "compose-state").canCompose()).isTrue();
        assertThat(mine.getRefreshTokenEnc()).isEqualTo("old");
        assertThat(mine.getTokenIssuedAt()).isEqualTo(now.minusDays(3));
    }

    private void assertUpgradeFailed() {
        assertThatThrownBy(() -> service.completeConnection("code", "compose-state"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(MailErrorCode.OAUTH_SCOPE_UPGRADE_FAILED));
    }

    @Test
    void 보완_수집_기간은_최대_30일이다() {
        MailConnection mine = MailConnection.connect(me, "pm@weave.io", "old", now.minusDays(60));

        assertThat(MailConnectionService.backfillDays(mine, now)).isEqualTo(30);
    }

    @Test
    void 재연결_주소에는_기존_계정을_login_hint로_넣고_만료_예정_시각을_알려준다() {
        MailConnection mine = MailConnection.connect(me, "pm@weave.io", "old", now.minusDays(6));
        mine.expire(now.minusDays(1));
        when(connections.findByCompanyMemberId(me)).thenReturn(Optional.of(mine));
        when(stateCodec.issue(me)).thenReturn("s");
        when(properties.refreshTokenTtlDays()).thenReturn(7);

        service.authorizeUrl(me);
        var view = service.getConnection(me).orElseThrow();

        verify(gmail).authorizationUrl("s", "pm@weave.io", true);
        assertThat(view.tokenExpiresAt()).isEqualTo(now.plusDays(1));
        assertThat(MailConnectionStatus.valueOf(view.connectionStatus())).isEqualTo(MailConnectionStatus.EXPIRED);
    }
}
