package com.weave.changerequest.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestAttachmentRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ChangeRequestQuerySummaryTest {

    private final ChangeRequestRepository changeRequests = mock(ChangeRequestRepository.class);
    private final RequestSourceRepository sources = mock(RequestSourceRepository.class);
    private final RequestAttachmentRepository attachments = mock(RequestAttachmentRepository.class);
    private final ChangeRequestQueryService service = new ChangeRequestQueryService(
            mock(ChangeIdentityGateway.class), changeRequests, sources, attachments, mock(ChangeProjectGateway.class));

    @Test
    @DisplayName("상세 JSON은 목록과 같은 메일 분류 상태를 반환하고 알 수 없는 상태는 노출하지 않는다")
    void serializesIntakeStatus() {
        UUID projectId = UUID.randomUUID(), crId = UUID.randomUUID();
        ChangeRequest cr = ChangeRequest.create(projectId, null, "CR-2", "합성 메일", "NORMAL", "RECEIVED",
                OffsetDateTime.now(), UUID.randomUUID());
        when(changeRequests.findActiveById(crId)).thenReturn(Optional.of(cr));
        var mapper = new ObjectMapper().findAndRegisterModules();
        cr.recordIntake("OTHER", 0.0, "NER_UNAVAILABLE", true);
        for (String status : List.of("MASKED", "CHECKED", "HELD", "OFF", "UNKNOWN")) {
            cr.recordIntakeMaskingStatus(status);
            var json = mapper.valueToTree(service.getDetail(projectId, crId, UUID.randomUUID()));
            assertThat(json.at("/intake/maskingStatus").asText()).isEqualTo(status);
            assertThat(json.at("/intake/reason").asText()).isEqualTo("NER_UNAVAILABLE");
        }
        cr.recordIntakeMaskingStatus("INVALID");
        assertThat(service.getDetail(projectId, crId).intake().maskingStatus()).isNull();
    }

    @Test
    @DisplayName("상세의 원문마다 Agent 1 요약을 함께 내보낸다 (분석 전이면 null)")
    void includesSourceSummary() {
        UUID projectId = UUID.randomUUID(), crId = UUID.randomUUID();
        ChangeRequest cr = ChangeRequest.create(projectId, null, "CR-1", "메일 제목", "NORMAL", "RECEIVED",
                OffsetDateTime.now(), UUID.randomUUID());
        RequestSource analyzed = RequestSource.create(cr, "원문1", null, null, "EMAIL", OffsetDateTime.now(), "h1",
                OffsetDateTime.now(), UUID.randomUUID());
        analyzed.updateSummary("상품 검색 필터 유지와 영문 상세페이지 추가를 요청함.");
        RequestSource pending = RequestSource.create(cr, "원문2", null, null, "EMAIL", OffsetDateTime.now(), "h2",
                OffsetDateTime.now(), UUID.randomUUID());
        when(changeRequests.findActiveById(crId)).thenReturn(Optional.of(cr));
        when(sources.findAllByChangeRequestId(crId)).thenReturn(List.of(analyzed, pending));
        when(attachments.findAllByChangeRequestId(crId)).thenReturn(List.of());

        assertThat(service.getDetail(projectId, crId).intake()).isNull();
        cr.recordIntakeMaskingStatus("MASKED");
        var detail = service.getDetail(projectId, crId);
        assertThat(detail.intake().maskingStatus()).isEqualTo("MASKED");
        assertThat(detail.sources().getFirst().originalText()).isEqualTo("원문1");

        assertThat(detail.sources()).extracting(s -> s.summary())
                .containsExactly("상품 검색 필터 유지와 영문 상세페이지 추가를 요청함.", null);
    }
}
