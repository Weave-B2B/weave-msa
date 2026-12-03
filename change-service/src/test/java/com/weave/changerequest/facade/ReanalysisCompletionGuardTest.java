package com.weave.changerequest.facade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.ReviewVersion;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.changerequest.service.ReviewQueryService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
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

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness=Strictness.LENIENT)
class ReanalysisCompletionGuardTest {
    @Mock ChangeRequestRepository changeRequestRepository;
    @Mock ReviewVersionRepository reviewVersionRepository;
    @Mock EntityManager entityManager;
    @Mock ObjectProvider<ReviewQueryService> reviewQueryServiceProvider;
    @Mock ReviewQueryService queries;
    @InjectMocks ChangeRequestFacade injected;
    ChangeRequestFacade facade;
    final UUID requestId=UUID.randomUUID(), reviewId=UUID.randomUUID(), projectId=UUID.randomUUID(), sourceId=UUID.randomUUID();
    ChangeRequest request;
    ReviewVersion review;

    @BeforeEach
    void setUp() {
        org.springframework.test.util.ReflectionTestUtils.setField(injected, "entityManager", entityManager);
        facade=spy(injected);
        request=mock(ChangeRequest.class);
        review=mock(ReviewVersion.class);
        when(reviewVersionRepository.findWithChangeRequest(reviewId)).thenReturn(Optional.of(review));
        when(review.getReviewVersionId()).thenReturn(reviewId);
        when(review.getProjectId()).thenReturn(projectId);
        when(review.getChangeRequest()).thenReturn(request);
        when(request.getProjectId()).thenReturn(projectId);
        when(request.getChangeRequestId()).thenReturn(requestId);
        when(request.getReviewVersion()).thenReturn(review);
        when(changeRequestRepository.findForReviewCreation(projectId,requestId)).thenReturn(Optional.of(request));
        when(changeRequestRepository.findActiveById(requestId)).thenReturn(Optional.of(request));
        when(reviewQueryServiceProvider.getObject()).thenReturn(queries);
        var detail=mock(ReviewDetailResponse.class);
        when(detail.changeRequestId()).thenReturn(requestId);
        when(detail.itemRevision()).thenReturn(3L);
        when(detail.questionRevision()).thenReturn(2L);
        when(queries.getDetail(projectId,requestId,reviewId)).thenReturn(detail);
        doReturn(new ChangeRequestSourceContext(requestId,projectId,"title",sourceId,"text",null)).when(facade).getLatestSourceContext(requestId);
    }

    @Test
    void locksRequestAndReviewBeforeClearingMatchingRevision() {
        assertThat(facade.completeReanalysis(reviewId,3,2,sourceId)).isTrue();
        var ordered=inOrder(entityManager,request);
        ordered.verify(entityManager).refresh(request,LockModeType.PESSIMISTIC_WRITE);
        ordered.verify(entityManager).refresh(review,LockModeType.PESSIMISTIC_WRITE);
        ordered.verify(request).clearNeedsReanalysis();
    }

    @Test
    void leavesFlagSetForChangedItemsAnswersOrSource() {
        assertThat(facade.completeReanalysis(reviewId,2,2,sourceId)).isFalse();
        assertThat(facade.completeReanalysis(reviewId,3,1,sourceId)).isFalse();
        assertThat(facade.completeReanalysis(reviewId,3,2,UUID.randomUUID())).isFalse();
        verify(request,never()).clearNeedsReanalysis();
    }
}
