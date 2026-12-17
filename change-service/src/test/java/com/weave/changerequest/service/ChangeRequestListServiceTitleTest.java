package com.weave.changerequest.service;

import com.weave.changerequest.dto.ChangeRequestListQuery;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.scope.facade.ScopeFacade;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ChangeRequestListServiceTitleTest {

    private final ChangeRequestRepository changeRequestRepository = mock(ChangeRequestRepository.class);
    private final RequestSourceRepository requestSourceRepository = mock(RequestSourceRepository.class);
    private final ScopeFacade scopeFacade = mock(ScopeFacade.class);
    private final ChangeRequestListService service = new ChangeRequestListService(changeRequestRepository,
            mock(Validator.class), mock(ChangeProjectGateway.class), mock(ChangeIdentityGateway.class),
            mock(RequestItemRepository.class), requestSourceRepository, scopeFacade, mock(com.weave.run.facade.OrchestrationFacade.class), mock(com.weave.changerequest.repository.ChangeRequestFavoriteRepository.class),
            mock(ChangeRequestViewService.class), com.weave.testing.ReadTransactionTestSupport.manager(), mock(com.weave.estimate.facade.EstimateFacade.class));

    private ChangeRequest changeRequest(String subject) {
        ChangeRequest cr = ChangeRequest.create(UUID.randomUUID(), null, "CR-1", subject, "MEDIUM", "RECEIVED",
                OffsetDateTime.now(), UUID.randomUUID());
        ReflectionTestUtils.setField(cr, "changeRequestId", UUID.randomUUID());
        return cr;
    }

    private RequestSourceRepository.ListSource row(UUID id, String title) {
        return row(id, title, "EMAIL", OffsetDateTime.parse("2026-10-28T09:00:00+09:00"));
    }

    private RequestSourceRepository.ListSource row(UUID id, String title, String channel, OffsetDateTime receivedAt) {
        return new RequestSourceRepository.ListSource() {
            public UUID getChangeRequestId() { return id; }
            public String getTitle() { return title; }
            public String getRequester() { return title == null ? null : "고객 " + title; }
            public String getChannel() { return channel; }
            public OffsetDateTime getReceivedAt() { return receivedAt; }
            public String getSummary() { return title == null ? null : title + " 요약"; }
        };
    }

    @Test
    @DisplayName("목록의 aiTitle은 첫 메일의 Agent 1 제목이고, 메일 원제목(title)은 그대로 둔다")
    @SuppressWarnings("unchecked")
    void listsFirstSourceAiTitle() {
        ChangeRequest analyzed = changeRequest("상품 검색 기능 및 영문 상세페이지 추가 검토 요청");
        ChangeRequest pending = changeRequest("분석 전 메일");
        when(changeRequestRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(analyzed, pending)));
        when(scopeFacade.summarize(any())).thenReturn(Map.of());
        UUID id = analyzed.getChangeRequestId();
        when(requestSourceRepository.findListSources(any())).thenReturn(List.of(
                row(id, "검색 필터·영문 상세페이지"), row(id, "회신 일정 조정"), row(pending.getChangeRequestId(), null)));

        var items = service.getList(analyzed.getProjectId(), UUID.randomUUID(),
                new ChangeRequestListQuery(null, null, null, null, null, null, null, null)).items();

        assertThat(items.get(0).title()).isEqualTo("상품 검색 기능 및 영문 상세페이지 추가 검토 요청");
        assertThat(items.get(0).aiTitle()).isEqualTo("검색 필터·영문 상세페이지");
        assertThat(items.get(1).aiTitle()).isNull();
    }

    @Test
    @DisplayName("목록 항목에 첫 원문의 요청자·채널·수신 시각·요약과 출처 최대 3건을 싣는다")
    @SuppressWarnings("unchecked")
    void listsFirstSourceAndUpToThreeSources() {
        ChangeRequest cr = changeRequest("리뷰 기능 추가");
        ChangeRequest empty = changeRequest("원문 없음");
        when(changeRequestRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(cr, empty)));
        when(scopeFacade.summarize(any())).thenReturn(Map.of());
        UUID id = cr.getChangeRequestId();
        OffsetDateTime first = OffsetDateTime.parse("2026-10-28T09:00:00+09:00");
        when(requestSourceRepository.findListSources(any())).thenReturn(List.of(
                row(id, "첫 메일", "EMAIL", first), row(id, "회신", "EMAIL", first.plusHours(1)),
                row(id, "통화", "PHONE", first.plusHours(2)), row(id, "추가 회신", "EMAIL", first.plusHours(3))));

        var items = service.getList(cr.getProjectId(), UUID.randomUUID(),
                new ChangeRequestListQuery(null, null, null, null, null, null, null, null)).items();

        assertThat(items.get(0).requester()).isEqualTo("고객 첫 메일");
        assertThat(items.get(0).channel()).isEqualTo("EMAIL");
        assertThat(items.get(0).receivedAt()).isEqualTo(first);
        assertThat(items.get(0).summary()).isEqualTo("첫 메일 요약");
        assertThat(items.get(0).sources()).extracting(s -> s.channel()).containsExactly("EMAIL", "EMAIL", "PHONE");
        assertThat(items.get(1).requester()).isNull();
        assertThat(items.get(1).sources()).isEmpty();
    }
    @Test
    @DisplayName("프로젝트 목록의 외부 호출은 트랜잭션 밖이다")
    void projectListGatewaysRunOutsideTransaction() {
        var gateway = (ChangeProjectGateway) ReflectionTestUtils.getField(service, "projectFacade");
        org.mockito.Mockito.doAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return null;
        }).when(gateway).requireProject(any());
        when(changeRequestRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        var manager = com.weave.testing.ReadTransactionTestSupport.manager();
        com.weave.testing.ReadTransactionTestSupport.proxy(service, manager).getList(UUID.randomUUID(), UUID.randomUUID(),
                new ChangeRequestListQuery(null, null, null, null, null, null, null, null));
    }

}
