package com.weave.common.ai.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** G-12: 재시도는 같은 분석 행을 QUEUED로 되돌리고 재시도 횟수를 올린다. */
class AiAnalysisRetryTest {

    @Test
    void requeueForRetryResetsFailureStateAndIncrementsRetryCount() {
        OffsetDateTime created = OffsetDateTime.now().minusHours(1);
        AiAnalysis analysis = AiAnalysis.queued(UUID.randomUUID(), "SCOPE", "{\"a\":1}", "hash",
                UUID.randomUUID(), created);
        analysis.fail("MODEL_TIMEOUT", true, OffsetDateTime.now());

        OffsetDateTime retriedAt = OffsetDateTime.now();
        analysis.requeueForRetry(retriedAt);

        assertEquals("QUEUED", analysis.getAnalysisStatus());
        assertNull(analysis.getErrorCode());
        assertNull(analysis.getCompletedAt());
        assertFalse(Boolean.TRUE.equals(analysis.getRetryable()));
        assertEquals(1, analysis.getRetryCount());
        assertEquals(retriedAt, analysis.getAnalysisCreatedAt());
        // 원본 입력은 유지한다(재발행 시 그대로 사용).
        assertEquals("{\"a\":1}", analysis.getInputSnapshot());
    }

    @Test
    void retryCountKeepsIncreasing() {
        AiAnalysis analysis = AiAnalysis.queued(UUID.randomUUID(), "SCOPE", "{}", "hash",
                UUID.randomUUID(), OffsetDateTime.now());
        analysis.fail("MODEL_TIMEOUT", true, OffsetDateTime.now());

        analysis.requeueForRetry(OffsetDateTime.now());
        analysis.fail("MODEL_TIMEOUT", true, OffsetDateTime.now());
        analysis.requeueForRetry(OffsetDateTime.now());

        assertEquals(2, analysis.getRetryCount());
        assertEquals("QUEUED", analysis.getAnalysisStatus());
        assertTrue(analysis.getRequestedBy() != null);
    }
}
