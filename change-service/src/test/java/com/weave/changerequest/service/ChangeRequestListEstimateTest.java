package com.weave.changerequest.service;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.changerequest.dto.ChangeRequestListResponse;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.estimate.dto.EstimateBrief;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.facade.ScopeFacade;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChangeRequestListEstimateTest {

    private final ChangeIdentityGateway identity = mock(ChangeIdentityGateway.class);
    private final EstimateFacade estimates = mock(EstimateFacade.class);
    private final ChangeRequestListService service = new ChangeRequestListService(mock(ChangeRequestRepository.class),
            mock(Validator.class), mock(ChangeProjectGateway.class), identity, mock(RequestItemRepository.class),
            mock(RequestSourceRepository.class), mock(ScopeFacade.class), mock(com.weave.run.facade.OrchestrationFacade.class),
            mock(com.weave.changerequest.repository.ChangeRequestFavoriteRepository.class), mock(ChangeRequestViewService.class),
            com.weave.testing.ReadTransactionTestSupport.manager(), estimates);

    private final UUID actor = UUID.randomUUID();
    private final EstimateBrief brief = new EstimateBrief(new BigDecimal("4.75"), new BigDecimal("38"),
            new BigDecimal("1130000"), "KRW", false);

    private ChangeRequestListResponse.ItemResponse item(UUID projectId, UUID reviewId, UUID itemId) {
        return new ChangeRequestListResponse.ItemResponse(UUID.randomUUID(), projectId, null, "CR-1", "요청", null,
                "NORMAL", "RECEIVED", false, null, reviewId, null, null, null, null, null, List.of(),
                itemId == null ? List.of() : List.of(new ChangeRequestListResponse.RequestItemResponse(itemId, "항목", null, null)),
                null, false, null, false, null);
    }

    @SuppressWarnings("unchecked")
    private List<ChangeRequestListResponse.ItemResponse> attach(List<ChangeRequestListResponse.ItemResponse> items) {
        return (List<ChangeRequestListResponse.ItemResponse>) ReflectionTestUtils.invokeMethod(service, "withEstimates", items, actor);
    }

    @Test
    @DisplayName("PM·관리자(UPDATE 권한)에게는 원가까지, 그 외에는 공수만 싣는다. 권한 확인은 프로젝트별 1번")
    void costOnlyForManagers() {
        UUID managed = UUID.randomUUID(), member = UUID.randomUUID();
        UUID r1 = UUID.randomUUID(), r2 = UUID.randomUUID(), r3 = UUID.randomUUID();
        UUID i1 = UUID.randomUUID(), i2 = UUID.randomUUID(), i3 = UUID.randomUUID();
        when(estimates.briefs(any())).thenReturn(Map.of(r1, brief, r2, brief, r3, brief));
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(identity)
                .assertChangeRequestPermission(actor, member, ChangeRequestAction.UPDATE);

        var result = attach(List.of(item(managed, r1, i1), item(managed, r2, i2), item(member, r3, i3)));

        assertThat(result.get(0).estimate()).isEqualTo(brief);
        assertThat(result.get(1).estimate()).isEqualTo(brief);
        assertThat(result.get(2).estimate().totalCost()).isNull();
        assertThat(result.get(2).estimate().totalMd()).isEqualByComparingTo("4.75");
        verify(identity).assertChangeRequestPermission(actor, managed, ChangeRequestAction.UPDATE);
        verify(identity).assertChangeRequestPermission(actor, member, ChangeRequestAction.UPDATE);
    }

    @Test
    @DisplayName("검토 버전·항목이 없거나 산정 라인이 없으면 산정 요약을 붙이지 않고 권한도 묻지 않는다")
    void noEstimateWithoutLines() {
        UUID project = UUID.randomUUID();
        when(estimates.briefs(any())).thenReturn(Map.of());

        var result = attach(List.of(item(project, null, null), item(project, UUID.randomUUID(), UUID.randomUUID())));

        assertThat(result).allSatisfy(row -> assertThat(row.estimate()).isNull());
        verify(identity, never()).assertChangeRequestPermission(any(), eq(project), eq(ChangeRequestAction.UPDATE));
    }
}
