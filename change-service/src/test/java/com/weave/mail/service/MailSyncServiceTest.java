package com.weave.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailConnectionStatus;
import com.weave.mail.exception.GmailTokenRevokedException;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.MailIngestService.Outcome;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MailSyncServiceTest {

    private final MailConnectionRepository repo = mock(MailConnectionRepository.class);
    private final GmailApiClient gmail = mock(GmailApiClient.class);
    private final MailIngestService ingest = mock(MailIngestService.class);
    private final TokenCipher cipher = mock(TokenCipher.class);
    private final MailMembershipGuard guard = mock(MailMembershipGuard.class);
    @org.junit.jupiter.api.BeforeEach void activeMember() { when(guard.allow(any())).thenReturn(true); }
    private final MailSyncService service = new MailSyncService(repo, gmail, ingest, cipher, Clock.systemUTC(), guard);

    @Test
    void 비활성_구성원은_Gmail_조회_전에_중단한다() {
        UUID id = UUID.randomUUID();
        MailConnection c = MailConnection.connect(UUID.randomUUID(), "synthetic@example.invalid", "enc", OffsetDateTime.now());
        when(repo.findForSync(id)).thenReturn(Optional.of(c));
        when(guard.allow(c)).thenReturn(false);
        assertThat(service.sync(id).result()).isEqualTo("SKIPPED_INACTIVE_MEMBER");
        assertThat(service.resync(id, 3).result()).isEqualTo("SKIPPED_INACTIVE_MEMBER");
        org.mockito.Mockito.verifyNoInteractions(gmail, cipher, ingest);
    }

    @Test
    void 기간_재수집은_최근_N일_메일을_다시_훑고_historyId는_그대로_둔다() {
        UUID id = UUID.randomUUID();
        MailConnection c = MailConnection.connect(UUID.randomUUID(), "pm@weave.io", "enc", OffsetDateTime.now(ZoneOffset.UTC));
        c.synced(500L, OffsetDateTime.now(ZoneOffset.UTC));
        when(repo.findForSync(id)).thenReturn(Optional.of(c));
        when(cipher.decrypt("enc")).thenReturn("rt");
        when(gmail.searchMessageIds(eq("rt"), eq("newer_than:3d"), anyLong())).thenReturn(List.of("m1", "m2"));
        when(ingest.ingest(any(), eq("rt"), eq("m1"))).thenReturn(Outcome.COLLECTED);
        when(ingest.ingest(any(), eq("rt"), eq("m2"))).thenReturn(Outcome.DUPLICATE);

        var summary = service.resync(id, 3);

        assertThat(summary.result()).isEqualTo("OK");
        assertThat(summary.outcomes()).containsEntry(Outcome.COLLECTED, 1).containsEntry(Outcome.DUPLICATE, 1);
        assertThat(c.getLastHistoryId()).isEqualTo(500L);
        verify(gmail).searchMessageIds(eq("rt"), eq("newer_than:3d"), anyLong());
        // Gmail은 최신 메일부터 준다 → 오래된 메일(m2)부터 수집해야 회신이 원래 메일 뒤에 붙는다
        var order = org.mockito.Mockito.inOrder(ingest);
        order.verify(ingest).ingest(any(), eq("rt"), eq("m2"));
        order.verify(ingest).ingest(any(), eq("rt"), eq("m1"));
    }

    @Test
    void 토큰이_만료되면_사용자_해제와_구분해_EXPIRED로_바꾼다() {
        UUID id = UUID.randomUUID();
        MailConnection c = MailConnection.connect(UUID.randomUUID(), "pm@weave.io", "enc", OffsetDateTime.now(ZoneOffset.UTC));
        c.synced(500L, OffsetDateTime.now(ZoneOffset.UTC));
        when(repo.findForSync(id)).thenReturn(Optional.of(c));
        when(cipher.decrypt("enc")).thenReturn("rt");
        when(gmail.listAddedMessages("rt", 500L)).thenThrow(new GmailTokenRevokedException("invalid_grant"));

        var summary = service.sync(id);

        assertThat(summary.result()).isEqualTo("EXPIRED");
        assertThat(c.getConnectionStatus()).isEqualTo(MailConnectionStatus.EXPIRED);
    }

    @Test
    void 기간은_1에서_30일까지만_허용한다() {
        assertThatThrownBy(() -> service.resync(UUID.randomUUID(), 0)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.resync(UUID.randomUUID(), 31)).isInstanceOf(BusinessException.class);
    }

    @Test
    void 재시도해도_안_되는_업무_오류는_건너뛰고_다음_메일을_계속_수집한다() {
        UUID id = UUID.randomUUID();
        MailConnection c = MailConnection.connect(UUID.randomUUID(), "pm@weave.io", "enc", OffsetDateTime.now(ZoneOffset.UTC));
        c.synced(500L, OffsetDateTime.now(ZoneOffset.UTC));
        when(repo.findForSync(id)).thenReturn(Optional.of(c));
        when(cipher.decrypt("enc")).thenReturn("rt");
        when(gmail.listAddedMessages("rt", 500L)).thenReturn(new GmailApiClient.HistoryResult(List.of("bad", "ok"), 510L));
        when(ingest.ingest(any(), eq("rt"), eq("bad")))
                .thenThrow(new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN));
        when(ingest.ingest(any(), eq("rt"), eq("ok"))).thenReturn(Outcome.COLLECTED);

        var summary = service.sync(id);

        assertThat(summary.result()).isEqualTo("OK");
        assertThat(summary.outcomes()).containsEntry(Outcome.FAILED, 1).containsEntry(Outcome.COLLECTED, 1);
        assertThat(c.getLastHistoryId()).isEqualTo(510L);
    }
}
