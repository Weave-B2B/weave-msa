package com.weave.run.service;

import com.weave.global.exception.BusinessException;
import com.weave.run.exception.RunErrorCode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Run 단위 작업 점유. AI 워커가 이어 실행 작업을 시작할 때 잡고, 도는 동안 연장하고, 끝나면 놓는다.
 * 만료 시각이 지나면(워커 중단) 다른 작업이 잡을 수 있다. 복구 스케줄러는 점유 중인 Run을 다시 보내지 않는다.
 */
@Service
@RequiredArgsConstructor
public class RunWorkerLeaseStore {
    static final int MAX_TTL_SECONDS = 600;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** 비어 있거나 만료됐거나 같은 토큰이면 잡는다. 다른 작업이 점유 중이면 false */
    @Transactional
    public boolean acquire(UUID runId, UUID token, String operationId, int ttlSeconds) {
        var now = OffsetDateTime.now(clock);
        try {
            return !jdbc.queryForList("""
                INSERT INTO change.run_worker_lease AS l (run_id,holder_token,operation_id,acquired_at,expires_at)
                VALUES (?,?,?,?,?) ON CONFLICT (run_id) DO UPDATE
                SET holder_token=excluded.holder_token, operation_id=excluded.operation_id,
                    acquired_at=excluded.acquired_at, expires_at=excluded.expires_at
                WHERE l.expires_at<=? OR l.holder_token=excluded.holder_token
                RETURNING run_id
                """, UUID.class, runId, token, operationId, now, now.plusSeconds(ttl(ttlSeconds)), now).isEmpty();
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(RunErrorCode.NOT_FOUND);
        }
    }

    /** 점유를 연장한다. 이미 다른 작업에 넘어갔으면 false */
    @Transactional
    public boolean renew(UUID runId, UUID token, int ttlSeconds) {
        return jdbc.update("UPDATE change.run_worker_lease SET expires_at=? WHERE run_id=? AND holder_token=?",
                OffsetDateTime.now(clock).plusSeconds(ttl(ttlSeconds)), runId, token) > 0;
    }

    @Transactional
    public void release(UUID runId, UUID token) {
        jdbc.update("DELETE FROM change.run_worker_lease WHERE run_id=? AND holder_token=?", runId, token);
    }

    /** 만료되지 않은 작업 점유가 있는지 */
    public boolean busy(UUID runId) {
        return !jdbc.queryForList("SELECT run_id FROM change.run_worker_lease WHERE run_id=? AND expires_at>?",
                UUID.class, runId, OffsetDateTime.now(clock)).isEmpty();
    }

    private static int ttl(int seconds) {
        return Math.max(1, Math.min(seconds, MAX_TTL_SECONDS));
    }
}
