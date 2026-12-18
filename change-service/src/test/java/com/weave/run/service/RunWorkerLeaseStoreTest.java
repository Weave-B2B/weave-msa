package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.global.exception.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class RunWorkerLeaseStoreTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final Instant now = Instant.parse("2026-12-18T01:38:00Z");
    private final OffsetDateTime at = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
    private final RunWorkerLeaseStore store = new RunWorkerLeaseStore(jdbc, Clock.fixed(now, ZoneOffset.UTC));
    private final UUID runId = UUID.randomUUID();
    private final UUID token = UUID.randomUUID();

    @Test
    void acquireTakesFreeOrExpiredLeaseAndCapsTtl() {
        when(jdbc.queryForList(anyString(), eq(UUID.class), eq(runId), eq(token), eq("op-1"), eq(at),
                eq(at.plusSeconds(600)), eq(at))).thenReturn(List.of(runId));
        assertThat(store.acquire(runId, token, "op-1", 9999)).isTrue();
    }

    @Test
    void acquireFailsWhileAnotherJobHoldsIt() {
        when(jdbc.queryForList(anyString(), eq(UUID.class), eq(runId), eq(token), eq("op-2"), eq(at),
                eq(at.plusSeconds(120)), eq(at))).thenReturn(List.of());
        assertThat(store.acquire(runId, token, "op-2", 120)).isFalse();
    }

    @Test
    void acquireForUnknownRunIsNotFound() {
        when(jdbc.queryForList(anyString(), eq(UUID.class), eq(runId), eq(token), eq("op"), eq(at),
                eq(at.plusSeconds(120)), eq(at))).thenThrow(new DataIntegrityViolationException("fk"));
        assertThatThrownBy(() -> store.acquire(runId, token, "op", 120)).isInstanceOf(BusinessException.class);
    }

    @Test
    void renewReleaseAndBusyAreScopedToHolderAndExpiry() {
        when(jdbc.update("UPDATE change.run_worker_lease SET expires_at=? WHERE run_id=? AND holder_token=?",
                at.plusSeconds(120), runId, token)).thenReturn(1);
        assertThat(store.renew(runId, token, 120)).isTrue();
        store.release(runId, token);
        verify(jdbc).update("DELETE FROM change.run_worker_lease WHERE run_id=? AND holder_token=?", runId, token);
        when(jdbc.queryForList("SELECT run_id FROM change.run_worker_lease WHERE run_id=? AND expires_at>?",
                UUID.class, runId, at)).thenReturn(List.of(runId));
        assertThat(store.busy(runId)).isTrue();
    }
}
