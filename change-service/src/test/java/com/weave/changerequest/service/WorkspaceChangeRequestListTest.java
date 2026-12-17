package com.weave.changerequest.service;

import com.weave.changerequest.dto.WorkspaceChangeRequestListQuery;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.global.exception.BusinessException;
import com.weave.scope.facade.ScopeFacade;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkspaceChangeRequestListTest {

    private final ChangeRequestRepository changeRequestRepository = mock(ChangeRequestRepository.class);
    private final ChangeIdentityGateway commonFacade = mock(ChangeIdentityGateway.class);
    private final ChangeProjectGateway projectFacade = mock(ChangeProjectGateway.class);
    private final ScopeFacade scopeFacade = mock(ScopeFacade.class);
    private final ChangeRequestListService service = new ChangeRequestListService(changeRequestRepository,
            mock(Validator.class), projectFacade, commonFacade, mock(RequestItemRepository.class),
            mock(RequestSourceRepository.class), scopeFacade, mock(com.weave.run.facade.OrchestrationFacade.class), mock(com.weave.changerequest.repository.ChangeRequestFavoriteRepository.class),
            mock(ChangeRequestViewService.class), com.weave.testing.ReadTransactionTestSupport.manager(), mock(com.weave.estimate.facade.EstimateFacade.class));

    private final UUID actor = UUID.randomUUID();
    private final UUID mine = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    private ChangeRequest changeRequest(UUID projectId) {
        ChangeRequest cr = ChangeRequest.create(projectId, null, "CR-1", "요청", "MEDIUM", "RECEIVED",
                OffsetDateTime.now(), UUID.randomUUID());
        ReflectionTestUtils.setField(cr, "changeRequestId", UUID.randomUUID());
        return cr;
    }

    private WorkspaceChangeRequestListQuery query(List<UUID> projectIds, String sort) {
        return new WorkspaceChangeRequestListQuery(projectIds, null, null, sort, null, null);
    }

    @Test
    @DisplayName("참여 중인 프로젝트의 요청만 조회하고 프로젝트 이름·고객사를 붙인다")
    @SuppressWarnings("unchecked")
    void listsAccessibleProjectsWithLabels() {
        when(commonFacade.getProjectIdsOf(actor)).thenReturn(new LinkedHashSet<>(List.of(mine)));
        ChangeRequest cr = changeRequest(mine);
        when(changeRequestRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(cr)));
        when(scopeFacade.summarize(any())).thenReturn(Map.of());
        when(projectFacade.getProjectLabels(any())).thenReturn(Map.of(mine, new ChangeProjectGateway.ProjectLabel(mine, "모노마켓 커머스 구축", "모노마켓")));

        var items = service.getWorkspaceList(actor, query(List.of(), null)).items();

        assertThat(items).hasSize(1);
        assertThat(items.get(0).request().changeRequestId()).isEqualTo(cr.getChangeRequestId());
        assertThat(items.get(0).projectName()).isEqualTo("모노마켓 커머스 구축");
        assertThat(items.get(0).customerName()).isEqualTo("모노마켓");
    }

    @Test
    @DisplayName("접근 권한이 없는 프로젝트만 필터로 주면 빈 목록을 돌려주고 조회하지 않는다")
    @SuppressWarnings("unchecked")
    void ignoresInaccessibleProjectFilter() {
        when(commonFacade.getProjectIdsOf(actor)).thenReturn(new LinkedHashSet<>(List.of(mine)));

        var response = service.getWorkspaceList(actor, query(List.of(other), null));

        assertThat(response.items()).isEmpty();
        assertThat(response.totalElements()).isZero();
        verify(changeRequestRepository, never()).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    @DisplayName("OLDEST 정렬은 등록일 오름차순으로 조회한다")
    @SuppressWarnings("unchecked")
    void sortsOldestFirst() {
        when(commonFacade.getProjectIdsOf(actor)).thenReturn(new LinkedHashSet<>(List.of(mine)));
        when(changeRequestRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        service.getWorkspaceList(actor, query(List.of(), "oldest"));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(changeRequestRepository).findAll(any(Specification.class), pageable.capture());
        assertThat(pageable.getValue().getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    @DisplayName("정렬 값은 NEWEST·OLDEST만 허용한다")
    void rejectsUnknownSort() {
        assertThatThrownBy(() -> service.getWorkspaceList(actor, query(List.of(), "title")))
                .isInstanceOf(BusinessException.class);
    }
    @Test
    @DisplayName("워크스페이스 목록의 identity·project 호출은 트랜잭션 밖이다")
    void workspaceGatewaysRunOutsideTransaction() {
        when(commonFacade.getProjectIdsOf(actor)).thenAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return java.util.Set.of(mine);
        });
        when(changeRequestRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(changeRequest(mine))));
        when(projectFacade.getProjectLabels(any())).thenAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return Map.of();
        });
        var manager = com.weave.testing.ReadTransactionTestSupport.manager();
        com.weave.testing.ReadTransactionTestSupport.proxy(service, manager).getWorkspaceList(actor, query(List.of(), null));
    }

    @Test
    @DisplayName("목록 항목·페이지·이름표의 응답을 유지한다")
    void preservesPageAndLabels() {
        when(commonFacade.getProjectIdsOf(actor)).thenReturn(java.util.Set.of(mine));
        var cr = changeRequest(mine);
        when(changeRequestRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(cr), org.springframework.data.domain.PageRequest.of(1, 1), 3));
        when(projectFacade.getProjectLabels(any())).thenReturn(Map.of(mine, new ChangeProjectGateway.ProjectLabel(mine, "프로젝트", "고객")));
        var result = service.getWorkspaceList(actor, new WorkspaceChangeRequestListQuery(List.of(), null, null, null, 1, 1));
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(1);
        assertThat(result.totalElements()).isEqualTo(3);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.hasNext()).isTrue();
        assertThat(result.items().getFirst().request().title()).isEqualTo(cr.getChangeRequestTitle());
        assertThat(result.items().getFirst().projectName()).isEqualTo("프로젝트");
        assertThat(result.items().getFirst().customerName()).isEqualTo("고객");
    }

}
