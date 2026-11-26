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
            mock(RequestItemRepository.class), requestSourceRepository, scopeFacade);

    private ChangeRequest changeRequest(String subject) {
        ChangeRequest cr = ChangeRequest.create(UUID.randomUUID(), null, "CR-1", subject, "MEDIUM", "RECEIVED",
                OffsetDateTime.now(), UUID.randomUUID());
        ReflectionTestUtils.setField(cr, "changeRequestId", UUID.randomUUID());
        return cr;
    }

    private RequestSourceRepository.SourceTitle row(UUID id, String title) {
        return new RequestSourceRepository.SourceTitle() {
            public UUID getChangeRequestId() { return id; }
            public String getTitle() { return title; }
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
        when(requestSourceRepository.findTitles(any())).thenReturn(List.of(
                row(id, "검색 필터·영문 상세페이지"), row(id, "회신 일정 조정"), row(pending.getChangeRequestId(), null)));

        var items = service.getList(analyzed.getProjectId(), UUID.randomUUID(),
                new ChangeRequestListQuery(null, null, null, null, null, null, null, null)).items();

        assertThat(items.get(0).title()).isEqualTo("상품 검색 기능 및 영문 상세페이지 추가 검토 요청");
        assertThat(items.get(0).aiTitle()).isEqualTo("검색 필터·영문 상세페이지");
        assertThat(items.get(1).aiTitle()).isNull();
    }
}
