package com.weave.changerequest.facade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.QuestionAnswerRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class ChangeRequestFacadeMailTest {

    private final ReviewVersionRepository reviewVersionRepository = mock(ReviewVersionRepository.class);
    private final RequestItemRepository requestItemRepository = mock(RequestItemRepository.class);
    private final ChangeRequestRepository changeRequestRepository = mock(ChangeRequestRepository.class);
    private final QuestionAnswerRepository questionAnswerRepository = mock(QuestionAnswerRepository.class);
    private final RequestSourceRepository requestSourceRepository = mock(RequestSourceRepository.class);

    @SuppressWarnings("unchecked")
    private final ChangeRequestFacade facade = new ChangeRequestFacade(
            reviewVersionRepository,
            requestItemRepository,
            changeRequestRepository,
            questionAnswerRepository,
            requestSourceRepository,
            mock(ObjectProvider.class),
            mock(ObjectProvider.class),
            mock(ObjectProvider.class),
            mock(ObjectProvider.class),
            mock(ObjectProvider.class)
    );

    @Test
    void assertActiveInProject_passesWhenMatchAndThrowsNotFoundOnMismatchOrMissing() {
        UUID projectId = UUID.randomUUID();
        UUID otherProjectId = UUID.randomUUID();
        UUID crId = UUID.randomUUID();

        var cr = mock(ChangeRequest.class);
        when(cr.getProjectId()).thenReturn(projectId);
        when(changeRequestRepository.findActiveById(crId)).thenReturn(Optional.of(cr));

        facade.assertActiveInProject(projectId, crId);

        assertThatThrownBy(() -> facade.assertActiveInProject(otherProjectId, crId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.NOT_FOUND);

        UUID missingId = UUID.randomUUID();
        when(changeRequestRepository.findActiveById(missingId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> facade.assertActiveInProject(projectId, missingId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.NOT_FOUND);
    }

    @Test
    void findLatestMailThreadId_returnsNullWhenEmptyAndPicksLatestWhenMultiple() {
        UUID crId = UUID.randomUUID();
        when(requestSourceRepository.findAllByChangeRequestId(crId)).thenReturn(List.of());
        assertThat(facade.findLatestMailThreadId(crId)).isNull();

        OffsetDateTime t0 = OffsetDateTime.now();
        var older = mock(RequestSource.class);
        when(older.getExternalThreadId()).thenReturn("thread-old");
        when(older.getReceivedAt()).thenReturn(t0.minusHours(2));

        var blank = mock(RequestSource.class);
        when(blank.getExternalThreadId()).thenReturn(" ");
        when(blank.getReceivedAt()).thenReturn(t0.plusHours(1));

        var newer = mock(RequestSource.class);
        when(newer.getExternalThreadId()).thenReturn("thread-new");
        when(newer.getReceivedAt()).thenReturn(t0);

        when(requestSourceRepository.findAllByChangeRequestId(crId)).thenReturn(List.of(older, blank, newer));
        assertThat(facade.findLatestMailThreadId(crId)).isEqualTo("thread-new");
    }
}
