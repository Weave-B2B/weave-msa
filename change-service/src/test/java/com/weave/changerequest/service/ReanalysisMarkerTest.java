package com.weave.changerequest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReanalysisMarkerTest {
    private final ChangeRequestRepository repository = mock(ChangeRequestRepository.class);
    private final ReanalysisMarker marker = new ReanalysisMarker(repository);
    private final UUID projectId = UUID.randomUUID();
    private final UUID previousBaselineId = UUID.randomUUID();

    @Test
    @DisplayName("첫 기준선은 저장소를 호출하지 않고 0을 반환한다")
    void firstBaselineReturnsZeroWithoutRepositoryCall() {
        assertEquals(0, marker.markForBaselineChange(projectId, null));
        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("대상 변경 요청 모두를 재분석 필요로 표시하고 상태 집합을 전달한다")
    void marksAllTargetsAndReturnsCount() {
        ChangeRequest first = mock(ChangeRequest.class);
        ChangeRequest second = mock(ChangeRequest.class);
        when(repository.findCurrentBaselineTargetsForUpdate(eq(projectId), eq(previousBaselineId), anySet()))
                .thenReturn(List.of(first, second));
        assertEquals(2, marker.markForBaselineChange(projectId, previousBaselineId));
        verify(first).markNeedsReanalysis();
        verify(second).markNeedsReanalysis();
        verify(repository).findCurrentBaselineTargetsForUpdate(eq(projectId), eq(previousBaselineId),
                eq(java.util.Set.of("CLOSED", "CANCELLED", "DISMISSED")));
    }
}
