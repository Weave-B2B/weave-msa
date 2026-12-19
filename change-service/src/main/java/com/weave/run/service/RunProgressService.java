package com.weave.run.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.run.dto.RunProgressDtos.ProgressEventInput;
import com.weave.run.dto.RunProgressDtos.ProgressEventView;
import com.weave.run.dto.RunProgressDtos.RunProgressResponse;
import com.weave.run.repository.AnalysisRunRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Append-only 실시간 AI 진행 이벤트 저장/조회 서비스.
 * state_revision 낙관적 락과 분리된 change.run_progress 테이블을 사용해 기존 실행 경로와 락 경합을 일으키지 않는다.
 */
@Service
@RequiredArgsConstructor
public class RunProgressService {

    private static final Logger log = LoggerFactory.getLogger(RunProgressService.class);
    private static final int MAX_LIST_LIMIT = 500;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final AnalysisRunRepository analysisRunRepository;

    @Transactional
    public int appendProgress(UUID runId, List<ProgressEventInput> events) {
        if (runId == null || events == null || events.isEmpty()) {
            return 0;
        }
        if (!analysisRunRepository.existsById(runId)) {
            return 0;
        }
        String sql = """
                INSERT INTO change.run_progress (
                    run_id, event_id, stage_id, agent_id, agent_execution_id, attempt,
                    tool_call_id, event_type, icon_type, tool_name, status, message,
                    payload, duration_ms, occurred_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                ON CONFLICT (run_id, event_id) DO NOTHING
                """;
        int[][] counts = jdbc.batchUpdate(sql, events, events.size(), (ps, ev) -> {
            ps.setObject(1, runId);
            ps.setString(2, clip(ev.eventId(), 64));
            ps.setString(3, clip(ev.stageId(), 64));
            ps.setString(4, clip(ev.agentId(), 32));
            ps.setString(5, clipNullable(ev.agentExecutionId(), 64));
            ps.setInt(6, ev.attempt() != null && ev.attempt() > 0 ? ev.attempt() : 1);
            ps.setString(7, clipNullable(ev.toolCallId(), 64));
            ps.setString(8, clip(ev.eventType(), 40));
            ps.setString(9, clip(ev.iconType() != null && !ev.iconType().isBlank() ? ev.iconType() : "analysis", 24));
            ps.setString(10, clipNullable(ev.toolName(), 64));
            ps.setString(11, clip(ev.status(), 24));
            ps.setString(12, clip(ev.message(), 600));
            ps.setString(13, serializePayload(ev.argsSummary(), ev.resultSummary()));
            if (ev.durationMs() != null) {
                ps.setInt(14, ev.durationMs());
            } else {
                ps.setNull(14, java.sql.Types.INTEGER);
            }
            ps.setObject(15, parseOccurredAt(ev.occurredAt()));
        });
        int inserted = 0;
        for (int[] batch : counts) {
            for (int c : batch) {
                if (c > 0) inserted += c;
            }
        }
        return inserted;
    }

    @Transactional(readOnly = true)
    public Map<String, ProgressEventView> latestByStage(UUID runId) {
        if (runId == null) {
            return Map.of();
        }
        List<ProgressEventView> rows = jdbc.query("""
                SELECT DISTINCT ON (stage_id)
                    seq, event_id, run_id, stage_id, agent_id, agent_execution_id, attempt,
                    tool_call_id, event_type, icon_type, tool_name, status, message,
                    payload::text AS payload_json, duration_ms, occurred_at
                FROM change.run_progress
                WHERE run_id = ?
                ORDER BY stage_id, seq DESC
                """, this::mapRow, runId);
        Map<String, ProgressEventView> byStage = new LinkedHashMap<>();
        for (ProgressEventView row : rows) {
            byStage.put(row.stageId(), row);
        }
        return byStage;
    }

    @Transactional(readOnly = true)
    public RunProgressResponse listAfter(UUID runId, long afterSeq) {
        if (runId == null) {
            return new RunProgressResponse(null, afterSeq, List.of());
        }
        long safeAfter = Math.max(0L, afterSeq);
        List<ProgressEventView> events = jdbc.query("""
                SELECT seq, event_id, run_id, stage_id, agent_id, agent_execution_id, attempt,
                    tool_call_id, event_type, icon_type, tool_name, status, message,
                    payload::text AS payload_json, duration_ms, occurred_at
                FROM change.run_progress
                WHERE run_id = ? AND seq > ?
                ORDER BY seq ASC
                LIMIT ?
                """, this::mapRow, runId, safeAfter, MAX_LIST_LIMIT);
        long lastSeq = events.isEmpty() ? safeAfter : events.getLast().seq();
        return new RunProgressResponse(runId, lastSeq, events);
    }

    private ProgressEventView mapRow(ResultSet rs, int rowNum) throws SQLException {
        Map<String, Object> args = null;
        Map<String, Object> result = null;
        String payloadJson = rs.getString("payload_json");
        if (payloadJson != null && !payloadJson.isBlank()) {
            try {
                Map<String, Object> parsed = objectMapper.readValue(payloadJson, MAP_TYPE);
                Object rawArgs = parsed.get("args_summary");
                Object rawResult = parsed.get("result_summary");
                if (rawArgs instanceof Map<?, ?> m) {
                    args = castMap(m);
                }
                if (rawResult instanceof Map<?, ?> m) {
                    result = castMap(m);
                }
            } catch (Exception e) {
                log.debug("진행 이벤트 payload 역직렬화 생략: {}", e.getMessage());
            }
        }
        Integer duration = rs.getObject("duration_ms", Integer.class);
        Timestamp ts = rs.getTimestamp("occurred_at");
        String occurredAt = ts != null ? ts.toInstant().atOffset(ZoneOffset.UTC).toString() : null;
        return new ProgressEventView(
                rs.getLong("seq"),
                rs.getString("event_id"),
                rs.getObject("run_id", UUID.class),
                rs.getString("stage_id"),
                rs.getString("agent_id"),
                rs.getString("agent_execution_id"),
                rs.getInt("attempt"),
                rs.getString("tool_call_id"),
                rs.getString("event_type"),
                rs.getString("icon_type"),
                rs.getString("tool_name"),
                rs.getString("status"),
                rs.getString("message"),
                args,
                result,
                duration,
                occurredAt
        );
    }

    private String serializePayload(Map<String, Object> args, Map<String, Object> result) {
        if ((args == null || args.isEmpty()) && (result == null || result.isEmpty())) {
            return null;
        }
        Map<String, Object> wrapper = new LinkedHashMap<>();
        if (args != null && !args.isEmpty()) {
            wrapper.put("args_summary", args);
        }
        if (result != null && !result.isEmpty()) {
            wrapper.put("result_summary", result);
        }
        try {
            return objectMapper.writeValueAsString(wrapper);
        } catch (Exception e) {
            return null;
        }
    }

    private static OffsetDateTime parseOccurredAt(String raw) {
        if (raw != null && !raw.isBlank()) {
            try {
                return OffsetDateTime.parse(raw);
            } catch (Exception ignored) {
                try {
                    return Instant.parse(raw).atOffset(ZoneOffset.UTC);
                } catch (Exception ignored2) {
                    // fall back to now
                }
            }
        }
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> {
            if (k != null) out.put(String.valueOf(k), v);
        });
        return out;
    }

    private static String clip(String val, int max) {
        if (val == null) return "";
        return val.length() <= max ? val : val.substring(0, max);
    }

    private static String clipNullable(String val, int max) {
        if (val == null || val.isBlank()) return null;
        return val.length() <= max ? val : val.substring(0, max);
    }
}
