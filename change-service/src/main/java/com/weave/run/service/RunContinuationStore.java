package com.weave.run.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Joins the answer transaction. Claims are short DB operations, never held over HTTP. */
@Service
@RequiredArgsConstructor
public class RunContinuationStore {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public record Claim(UUID runId, UUID generation, UUID actor, UUID token, int attempts) {}

    @Transactional
    public void request(UUID runId, UUID actor) { insert(runId, actor, true); }

    @Transactional
    public void ensure(UUID runId, UUID actor) { insert(runId, actor, false); }

    private void insert(UUID runId, UUID actor, boolean replace) {
        String conflict = replace ? """
            DO UPDATE SET generation=excluded.generation, actor_member_id=excluded.actor_member_id,
            next_attempt_at=excluded.next_attempt_at, claim_token=NULL, claim_until=NULL, attempts=0, last_error=NULL
            """ : "DO NOTHING";
        // Give the request's immediate dispatch a head start; a crash still leaves this row committed.
        jdbc.update("""
            INSERT INTO change.run_continuation(run_id,generation,actor_member_id,next_attempt_at)
            VALUES (?,?,?,?) ON CONFLICT (run_id)
            """ + conflict, runId, UUID.randomUUID(), actor, OffsetDateTime.now(clock).plusSeconds(15));
    }

    public List<UUID> due() {
        var now = OffsetDateTime.now(clock);
        return jdbc.queryForList("""
            SELECT run_id FROM change.run_continuation
            WHERE next_attempt_at<=? AND (claim_until IS NULL OR claim_until<=?)
            ORDER BY next_attempt_at LIMIT 20
            """, UUID.class, now, now);
    }

    @Transactional
    public Claim claim(UUID runId) {
        var now = OffsetDateTime.now(clock);
        UUID token = UUID.randomUUID();
        var rows = jdbc.query("""
            UPDATE change.run_continuation SET claim_token=?, claim_until=?, attempts=attempts+1
            WHERE run_id=? AND next_attempt_at<=? AND (claim_until IS NULL OR claim_until<=?)
            RETURNING generation,actor_member_id,attempts
            """, (rs, n) -> new Claim(runId, rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), token, rs.getInt(3)),
                token, now.plusSeconds(120), runId, now, now);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @Transactional
    public void finish(Claim claim) {
        jdbc.update("DELETE FROM change.run_continuation WHERE run_id=? AND generation=? AND claim_token=?",
                claim.runId(), claim.generation(), claim.token());
    }

    @Transactional
    public void defer(Claim claim, int seconds, String errorCode) {
        jdbc.update("""
            UPDATE change.run_continuation SET next_attempt_at=?,claim_token=NULL,claim_until=NULL,last_error=?
            WHERE run_id=? AND generation=? AND claim_token=?
            """, OffsetDateTime.now(clock).plusSeconds(seconds), errorCode, claim.runId(), claim.generation(), claim.token());
    }
}
