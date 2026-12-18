package com.weave.changerequest.service;

import com.weave.change.integration.*;
import com.weave.changerequest.dto.*;
import com.weave.changerequest.entity.*;
import com.weave.changerequest.repository.*;
import com.weave.run.facade.OrchestrationFacade;
import com.weave.scope.facade.ScopeFacade;
import com.weave.testing.ReadTransactionTestSupport;
import jakarta.validation.Validator;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.OffsetDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ListReadTransactionTest {
    final ChangeRequestRepository requests = mock(ChangeRequestRepository.class);
    final ChangeRequestViewRepository views = mock(ChangeRequestViewRepository.class);
    final ChangeIdentityGateway identity = mock(ChangeIdentityGateway.class);
    final ChangeProjectGateway project = mock(ChangeProjectGateway.class);
    final UUID actor = UUID.randomUUID(), projectId = UUID.randomUUID();
    final OffsetDateTime joined = OffsetDateTime.parse("2026-01-01T00:00:00Z");
    final ChangeRequest cr = ChangeRequest.create(projectId, null, "CR-1", "요청", "NORMAL", "RECEIVED", joined.plusDays(1), actor);
    final ChangeRequestListService service;
    ListReadTransactionTest() {
        org.springframework.test.util.ReflectionTestUtils.setField(cr, "changeRequestId", UUID.randomUUID());
        var manager = ReadTransactionTestSupport.manager();
        service = ReadTransactionTestSupport.proxy(new ChangeRequestListService(requests, mock(Validator.class), project, identity,
                mock(RequestItemRepository.class), mock(RequestSourceRepository.class), mock(ScopeFacade.class),
                mock(OrchestrationFacade.class), mock(ChangeRequestFavoriteRepository.class),
                new ChangeRequestViewService(requests, views, identity), manager, mock(com.weave.estimate.facade.EstimateFacade.class)), manager);
    }
    void outside() { assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse(); }
    void inside() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    @DisplayName("권한·가입 시각 → 읽기 트랜잭션의 조회·신규 표시 → 이름표 순서를 지킨다")
    @SuppressWarnings("unchecked")
    void ordersGatewaysAndReadQueries(boolean workspace) {
        when(identity.getProjectIdsOf(actor)).thenAnswer(call -> { outside(); return Set.of(projectId); });
        doAnswer(call -> { outside(); return null; }).when(identity).assertChangeRequestPermission(any(), any(), any());
        doAnswer(call -> { outside(); return null; }).when(project).requireProject(any());
        when(identity.getMemberJoinedAt(actor)).thenAnswer(call -> { outside(); return joined; });
        when(requests.findAll(any(Specification.class), any(Pageable.class))).thenAnswer(call -> {
            inside(); return new PageImpl<>(List.of(cr));
        });
        when(views.findNewIds(eq(actor), any(), any(), eq(joined))).thenAnswer(call -> {
            inside(); return List.of(cr.getChangeRequestId());
        });
        when(requests.findChangeIds(any())).thenAnswer(call -> { inside(); return List.of(cr.getChangeRequestId()); });
        when(project.getProjectLabels(any())).thenAnswer(call -> { outside(); return Map.of(); });
        var expectedItem = new ChangeRequestListResponse.ItemResponse(cr.getChangeRequestId(), projectId,
                null, "CR-1", "요청", null, "NORMAL", "RECEIVED", false, cr.getCreatedAt(), null, null,
                null, null, null, null, List.of(), List.of(), null, false, null, true, null, "CHANGE");
        if (workspace) {
            var response = service.getWorkspaceList(actor, new WorkspaceChangeRequestListQuery(List.of(), null, null, null, null, null));
            assertThat(response).isEqualTo(new WorkspaceChangeRequestListResponse(
                    List.of(new WorkspaceChangeRequestListResponse.ItemResponse(expectedItem, null, null)), 0, 1, 1, 1, false));
            assertThat(response.items().getFirst().request().isNew()).isTrue();
            assertThat(response.items().getFirst().projectName()).isNull();
        } else {
            assertThat(service.getList(projectId, actor, new ChangeRequestListQuery(null, null, null, null, null, null, null, null)))
                    .isEqualTo(new ChangeRequestListResponse(List.of(expectedItem), 0, 1, 1, 1, false));
        }
        var order = inOrder(identity, project, requests, views);
        if (workspace) order.verify(identity).getProjectIdsOf(actor);
        else order.verify(project).requireProject(projectId);
        order.verify(identity).assertChangeRequestPermission(eq(actor), eq(projectId), any());
        order.verify(identity).getMemberJoinedAt(actor);
        order.verify(requests).findAll(any(Specification.class), any(Pageable.class));
        order.verify(views).findNewIds(eq(actor), eq(List.of(cr.getChangeRequestId())), any(), eq(joined));
        if (workspace) order.verify(project).getProjectLabels(List.of(projectId));
        verify(identity, times(1)).getMemberJoinedAt(actor);
    }
}
