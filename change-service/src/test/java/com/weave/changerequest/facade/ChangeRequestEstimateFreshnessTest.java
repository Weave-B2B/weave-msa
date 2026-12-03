package com.weave.changerequest.facade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.ReviewVersion;
import com.weave.changerequest.repository.ChangeRequestRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChangeRequestEstimateFreshnessTest {
    @Mock ChangeRequestRepository repository;
    @InjectMocks ChangeRequestFacade facade;

    @Test
    void requiresCurrentReviewAndNoReanalysisFlag() {
        var requestId = UUID.randomUUID();
        var reviewId = UUID.randomUUID();
        var request = mock(ChangeRequest.class);
        var review = mock(ReviewVersion.class);
        when(repository.findActiveById(requestId)).thenReturn(Optional.of(request));
        when(request.getReviewVersion()).thenReturn(review);
        when(review.getReviewVersionId()).thenReturn(reviewId);
        assertThat(facade.isCurrentEstimateReview(requestId, reviewId)).isTrue();
        assertThat(facade.isCurrentEstimateReview(requestId, UUID.randomUUID())).isFalse();
        when(request.getNeedsReanalysis()).thenReturn(true);
        assertThat(facade.isCurrentEstimateReview(requestId, reviewId)).isFalse();
        when(request.getNeedsReanalysis()).thenReturn(false);
        when(request.getProgressStatus()).thenReturn("NEEDS_REANALYSIS");
        assertThat(facade.isCurrentEstimateReview(requestId, reviewId)).isFalse();
        when(request.getProgressStatus()).thenReturn("IN_REVIEW");
        when(request.getReviewVersion()).thenReturn(null);
        assertThat(facade.isCurrentEstimateReview(requestId, reviewId)).isFalse();
    }
}
