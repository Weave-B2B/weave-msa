package com.weave.changerequest.facade;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.weave.changerequest.dto.CreateReviewVersionRequest;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.ReviewVersion;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.service.ReviewVersionService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;

/** 오케스트레이션 시작 시 검토 버전 v1 보장 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EnsureReviewVersionTest {
    @Mock ChangeRequestRepository changeRequestRepository;
    @Mock ObjectProvider<ReviewVersionService> reviewVersionServiceProvider;
    @Mock ReviewVersionService reviewVersionService;
    @InjectMocks ChangeRequestFacade facade;

    final UUID projectId = UUID.randomUUID(), requestId = UUID.randomUUID(), actor = UUID.randomUUID();
    ChangeRequest request;

    @BeforeEach
    void setUp() {
        request = mock(ChangeRequest.class);
        when(changeRequestRepository.findActiveById(requestId)).thenReturn(Optional.of(request));
        when(reviewVersionServiceProvider.getObject()).thenReturn(reviewVersionService);
    }

    @Test
    void createsFirstReviewVersionWhenMissing() {
        when(request.getReviewVersion()).thenReturn(null);
        facade.ensureCurrentReviewVersion(projectId, requestId, actor);
        verify(reviewVersionService).create(eq(projectId), eq(requestId), eq(actor), eq(new CreateReviewVersionRequest(null)));
    }

    @Test
    void keepsExistingReviewVersion() {
        when(request.getReviewVersion()).thenReturn(mock(ReviewVersion.class));
        facade.ensureCurrentReviewVersion(projectId, requestId, actor);
        verify(reviewVersionService, never()).create(any(), any(), any(), any());
    }

    @Test
    void usesVersionCreatedConcurrentlyButRethrowsOtherErrors() {
        when(request.getReviewVersion()).thenReturn(null);
        when(reviewVersionService.create(any(), any(), any(), any()))
                .thenThrow(new BusinessException(ChangeRequestErrorCode.REVIEW_VERSION_OUTDATED));
        facade.ensureCurrentReviewVersion(projectId, requestId, actor);

        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(reviewVersionService).create(any(), any(), any(), any());
        assertThatThrownBy(() -> facade.ensureCurrentReviewVersion(projectId, requestId, actor))
                .isInstanceOf(BusinessException.class);
    }
}
