package com.weave.common.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dispatch.AiAnalysisRequestedEvent;
import com.weave.common.ai.entity.AiAnalysis;
import com.weave.common.ai.facade.AiResultHandler;
import com.weave.common.ai.repository.AiAnalysisRepository;
import com.weave.common.ai.exception.AiAnalysisErrorCode;
import com.weave.global.exception.BusinessException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

/** G-12: 같은 행을 QUEUED로 되돌리고 원본 입력으로 재발행한다. 재시도 불가 상태는 409. */
class AiAnalysisServiceRetryTest {

    private final AiAnalysisRepository repository = mock(AiAnalysisRepository.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final AiAnalysisService service = new AiAnalysisService(repository, Clock.systemDefaultZone(),
            objectMapper, List.<AiResultHandler>of(), publisher);

    private UUID analysisId;

    @BeforeEach
    void setUp() {
        analysisId = UUID.randomUUID();
    }

    @Test
    void retryRequeuesAndRepublishesOriginalInput() throws Exception {
        AiAnalysis analysis = failed(true);
        when(repository.findById(analysisId)).thenReturn(Optional.of(analysis));

        AiJobView job = service.retry(analysisId);

        assertEquals("QUEUED", job.status());
        assertEquals(1, analysis.getRetryCount());
        org.mockito.ArgumentCaptor<AiAnalysisRequestedEvent> captor =
                org.mockito.ArgumentCaptor.forClass(AiAnalysisRequestedEvent.class);
        verify(publisher).publishEvent(captor.capture());
        AiAnalysisRequestedEvent event = captor.getValue();
        // 재발행은 원본 입력을 그대로 사용하고 분석 유형을 유지한다(id는 JPA 생성이라 검증하지 않음).
        assertEquals("SCOPE", event.analysisType());
        assertEquals(objectMapper.readTree("{\"item\":\"original\"}"), event.input());
    }

    @Test
    void retryRejectedWhenNotRetryableFlag() {
        AiAnalysis analysis = failed(false);
        when(repository.findById(analysisId)).thenReturn(Optional.of(analysis));

        BusinessException e = assertThrows(BusinessException.class, () -> service.retry(analysisId));
        assertEquals(AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE, e.getErrorCode());
        verify(publisher, never()).publishEvent(any());
    }

    @Test
    void retryRejectedWhenAlreadyCompleted() {
        AiAnalysis analysis = failed(true);
        analysis.complete("{}", OffsetDateTime.now());
        when(repository.findById(analysisId)).thenReturn(Optional.of(analysis));

        BusinessException e = assertThrows(BusinessException.class, () -> service.retry(analysisId));
        assertEquals(AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE, e.getErrorCode());
    }

    private AiAnalysis failed(boolean retryable) {
        AiAnalysis analysis = AiAnalysis.queued(UUID.randomUUID(), "SCOPE", "{\"item\":\"original\"}", "hash",
                UUID.randomUUID(), OffsetDateTime.now().minusMinutes(5));
        analysis.fail("MODEL_TIMEOUT", retryable, OffsetDateTime.now());
        return analysis;
    }
}
