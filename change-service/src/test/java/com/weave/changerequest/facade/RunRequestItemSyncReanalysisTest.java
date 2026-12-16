package com.weave.changerequest.facade;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.QuestionAnswerRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.changerequest.service.RequestItemService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** 총괄 실행이 자기 Agent 1 항목을 반영해도 '재분석 필요'가 새로 켜지지 않는다. */
class RunRequestItemSyncReanalysisTest {

    private final ChangeRequestRepository changeRequests = mock(ChangeRequestRepository.class);
    private final RequestItemService itemService = mock(RequestItemService.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<RequestItemService> itemProvider = mock(ObjectProvider.class);

    @SuppressWarnings("unchecked")
    private final ChangeRequestFacade facade = new ChangeRequestFacade(
            mock(ReviewVersionRepository.class), mock(RequestItemRepository.class), changeRequests,
            mock(QuestionAnswerRepository.class), mock(RequestSourceRepository.class),
            mock(ObjectProvider.class), itemProvider, mock(ObjectProvider.class),
            mock(ObjectProvider.class), mock(ObjectProvider.class));

    private final UUID projectId = UUID.randomUUID(), crId = UUID.randomUUID(), reviewId = UUID.randomUUID();
    private final SaveRequestItemsRequest request = new SaveRequestItemsRequest(0L, "총괄 Agent 1 요청 구조화 반영", List.of());

    @Test
    void runOwnItemSyncDoesNotLeaveReanalysisFlagOn() {
        var cr = mock(ChangeRequest.class);
        when(cr.getNeedsReanalysis()).thenReturn(false);
        when(changeRequests.findActiveById(crId)).thenReturn(Optional.of(cr));
        when(itemProvider.getObject()).thenReturn(itemService);

        facade.saveRunRequestItems(projectId, crId, reviewId, null, request);

        verify(itemService).save(eq(projectId), eq(crId), eq(reviewId), any(), eq(request));
        verify(cr).clearNeedsReanalysis();
    }

    @Test
    void flagThatWasAlreadyOnBeforeTheRunIsKept() {
        var cr = mock(ChangeRequest.class);
        when(cr.getNeedsReanalysis()).thenReturn(true);
        when(changeRequests.findActiveById(crId)).thenReturn(Optional.of(cr));
        when(itemProvider.getObject()).thenReturn(itemService);

        facade.saveRunRequestItems(projectId, crId, reviewId, null, request);

        verify(cr, never()).clearNeedsReanalysis();
    }
}
