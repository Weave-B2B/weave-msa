package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class RunContinuationStoreTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final Instant now = Instant.parse("2026-12-17T07:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final RunContinuationStore store = new RunContinuationStore(jdbc, clock);

    @Test
    void ensureReturnsInsertedOrExistingGeneration() {
        UUID runId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        UUID insertedGen = UUID.randomUUID();
        when(jdbc.queryForList(anyString(), eq(UUID.class), eq(runId), any(UUID.class), eq(actor),
                eq(OffsetDateTime.ofInstant(now.plusSeconds(15), ZoneOffset.UTC))))
                .thenReturn(List.of(insertedGen), List.of());
        UUID existingGen = UUID.randomUUID();
        when(jdbc.queryForList("SELECT generation FROM change.run_continuation WHERE run_id=?", UUID.class, runId))
                .thenReturn(List.of(existingGen));

        assertThat(store.ensure(runId, actor)).isEqualTo(insertedGen);
        assertThat(store.ensure(runId, actor)).isEqualTo(existingGen);
    }

    @Test
    void markDispatchedUpdatesNextAttemptAtWithGenerationAndUnclaimedGuard() {
        UUID runId = UUID.randomUUID();
        UUID generation = UUID.randomUUID();

        store.markDispatched(runId, generation, 180);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(
                sql.capture(),
                eq(OffsetDateTime.ofInstant(now.plusSeconds(180), ZoneOffset.UTC)),
                eq(runId),
                eq(generation));
        assertThat(sql.getValue())
                .contains("next_attempt_at=?")
                .contains("last_error=NULL")
                .contains("generation=?")
                .contains("claim_token IS NULL");
    }

    @Test
    void markDispatchedSkipsNullGenerationOrNonPositiveGrace() {
        UUID runId = UUID.randomUUID();
        store.markDispatched(runId, null, 180);
        store.markDispatched(runId, UUID.randomUUID(), 0);
        verify(jdbc, never()).update(anyString(), any(), any(), any());
    }
}
