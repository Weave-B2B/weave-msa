package com.weave.common.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.ai.entity.AiAnalysis;
import com.weave.common.ai.facade.AiResultHandler;
import com.weave.common.ai.repository.AiAnalysisRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

/** 결과 반영 중 대상 조회 404는 '없는 분석'과 구분해 거부(4xx)로 바꾼다 — 메시지가 버려져 QUEUED로 멈추지 않게. */
class AiAnalysisServiceCompleteTest {

    private final AiAnalysisRepository repository = mock(AiAnalysisRepository.class);
    private final AiResultHandler handler = mock(AiResultHandler.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AiAnalysisService service = new AiAnalysisService(repository, Clock.systemDefaultZone(),
            objectMapper, List.of(handler), mock(ApplicationEventPublisher.class));

    @Test
    void handlerNotFoundBecomesRejection() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(queued()));
        when(handler.analysisType()).thenReturn("SCOPE");
        doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "최종 합의를 찾을 수 없습니다."))
                .when(handler).onCompleted(any(), any(), any());

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.complete(id, objectMapper.createObjectNode()));
        assertEquals(GlobalErrorCode.INVALID_INPUT, e.getErrorCode());
    }

    @Test
    void unknownAnalysisStaysNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.complete(id, objectMapper.createObjectNode()));
        assertEquals(GlobalErrorCode.NOT_FOUND, e.getErrorCode());
    }

    private AiAnalysis queued() {
        return AiAnalysis.queued(UUID.randomUUID(), "SCOPE", "{}", "hash", UUID.randomUUID(), OffsetDateTime.now());
    }
}
