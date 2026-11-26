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
    private final MailConnectionService service = new MailConnectionService(
            connections, rules, gmail, properties, cipher, stateCodec, Clock.fixed(now.toInstant(), ZoneOffset.UTC), events);

    private final UUID me = UUID.randomUUID();
    private final MailConnection other = MailConnection.connect(UUID.randomUUID(), "pm@weave.io", "old", OffsetDateTime.now(ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(properties.oauthConfigured()).thenReturn(true);
        when(stateCodec.verify("state")).thenReturn(me);
        when(gmail.exchangeCode("code")).thenReturn(new OAuthGrant("rt", "PM@weave.io", true));
        when(cipher.encrypt("rt")).thenReturn("enc");
        when(connections.findByEmailAddress("pm@weave.io")).thenReturn(Optional.of(other));
        when(connections.findByCompanyMemberId(me)).thenReturn(Optional.empty());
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
        when(connections.findByCompanyMemberId(me)).thenReturn(Optional.of(mine));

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
        when(connections.findByCompanyMemberId(me)).thenReturn(Optional.of(mine));

        service.completeConnection("code", "state");

        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void 보완_수집_기간은_최대_30일이다() {
        MailConnection mine = MailConnection.connect(me, "pm@weave.io", "old", now.minusDays(60));

        assertThat(MailConnectionService.backfillDays(mine, now)).isEqualTo(30);
    }

    @Test
    void 재연결_주소에는_기존_계정을_login_hint로_넣고_만료_예정_시각을_알려준다() {
        MailConnection mine = MailConnection.connect(me, "pm@weave.io", "old", now.minusDays(6));
        when(connections.findByCompanyMemberId(me)).thenReturn(Optional.of(mine));
        when(stateCodec.issue(me)).thenReturn("s");
        when(properties.refreshTokenTtlDays()).thenReturn(7);

        service.authorizeUrl(me);
        var view = service.getConnection(me).orElseThrow();

        verify(gmail).authorizationUrl("s", "pm@weave.io");
        assertThat(view.tokenExpiresAt()).isEqualTo(now.plusDays(1));
        assertThat(MailConnectionStatus.valueOf(view.connectionStatus())).isEqualTo(MailConnectionStatus.ACTIVE);
    }
}
