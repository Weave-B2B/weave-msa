package com.weave.scope.service;

import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.scope.integration.ScopeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.exception.ScopeErrorCode;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScopeAccessCheckerTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID REQUEST_ITEM_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();

    @Mock
    private ScopeIdentityGateway commonFacade;

    @Mock
    private ChangeRequestFacade changeRequestFacade;

    @InjectMocks
    private ScopeAccessChecker scopeAccessChecker;

    @Test
    @DisplayName("권한이 있고 경로 프로젝트의 CR이면 B 현재 검토 버전 정보를 돌려준다")
    void requireChangeRequestReturnsCurrent() {
        UUID changeRequestId = UUID.randomUUID();
        CurrentReviewItems current = new CurrentReviewItems(changeRequestId, PROJECT_ID, UUID.randomUUID(), List.of());
        when(changeRequestFacade.getCurrentReviewItems(changeRequestId)).thenReturn(current);

        assertThat(scopeAccessChecker.requireChangeRequest(ACTOR_ID, PROJECT_ID, changeRequestId)).isEqualTo(current);
        verify(commonFacade).assertProjectAccess(ACTOR_ID, PROJECT_ID);
    }

    @Test
    @DisplayName("다른 프로젝트의 CR은 없는 CR과 같은 404")
    void requireChangeRequestOfOtherProjectReturns404() {
        UUID changeRequestId = UUID.randomUUID();
        when(changeRequestFacade.getCurrentReviewItems(changeRequestId)).thenReturn(
                new CurrentReviewItems(changeRequestId, UUID.randomUUID(), UUID.randomUUID(), List.of()));

        assertThatThrownBy(() -> scopeAccessChecker.requireChangeRequest(ACTOR_ID, PROJECT_ID, changeRequestId))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> {
                    assertThat(((BusinessException) e).getErrorCode()).isEqualTo(GlobalErrorCode.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("변경 요청을 찾을 수 없습니다.");
                });
    }

    @Test
    @DisplayName("CR 확인도 권한이 없으면 B를 조회하지 않는다")
    void requireChangeRequestWithoutAccessDoesNotLookUp() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(commonFacade).assertProjectAccess(ACTOR_ID, PROJECT_ID);

        assertThatThrownBy(() -> scopeAccessChecker.requireChangeRequest(ACTOR_ID, PROJECT_ID, UUID.randomUUID()))
                .isInstanceOf(BusinessException.class);
        verify(changeRequestFacade, never()).getCurrentReviewItems(any());
    }

    @Test
    @DisplayName("권한이 있고 경로 프로젝트의 항목이면 B 항목 정보를 돌려준다")
    void requireItemReturnsContext() {
        RequestItemContext context = context(PROJECT_ID, null);
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(context);

        assertThat(scopeAccessChecker.requireItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID)).isEqualTo(context);
        verify(commonFacade).assertProjectAccess(ACTOR_ID, PROJECT_ID);
    }

    @Test
    @DisplayName("프로젝트 권한이 없으면 G 예외(403)를 그대로 던지고 B를 조회하지 않는다")
    void requireItemWithoutAccessDoesNotLookUpItem() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(commonFacade).assertProjectAccess(ACTOR_ID, PROJECT_ID);

        assertErrorCode(() -> scopeAccessChecker.requireItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID),
                GlobalErrorCode.FORBIDDEN);
        verify(changeRequestFacade, never()).getRequestItemContext(any());
    }

    @Test
    @DisplayName("없는 항목이면 B 예외(404)를 그대로 던진다")
    void requireItemPropagatesMissingItem() {
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "요청 항목을 찾을 수 없습니다."));

        assertErrorCode(() -> scopeAccessChecker.requireItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID),
                GlobalErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("다른 프로젝트의 항목이면 없는 항목과 같은 404")
    void requireItemOfOtherProjectReturns404() {
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(context(UUID.randomUUID(), null));

        assertErrorCode(() -> scopeAccessChecker.requireItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID),
                GlobalErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("조회용 확인은 동결된 검토 버전도 통과한다")
    void requireItemAllowsFrozen() {
        RequestItemContext frozen = context(PROJECT_ID, OffsetDateTime.now(ZoneOffset.UTC));
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(frozen);

        assertThat(scopeAccessChecker.requireItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID)).isEqualTo(frozen);
    }

    @Test
    @DisplayName("변경용 확인은 동결되지 않은 검토 버전이면 통과한다")
    void requireEditableItemReturnsContext() {
        RequestItemContext context = context(PROJECT_ID, null);
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(context);

        assertThat(scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID)).isEqualTo(context);
    }

    @Test
    @DisplayName("변경용 확인에서 동결된 검토 버전이면 409")
    void requireEditableItemOnFrozenReturns409() {
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID))
                .thenReturn(context(PROJECT_ID, OffsetDateTime.now(ZoneOffset.UTC)));

        assertErrorCode(() -> scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID),
                ScopeErrorCode.REVIEW_VERSION_FROZEN);
    }

    @Test
    @DisplayName("변경용 확인에서 제외된 요청 항목이면 409")
    void requireEditableItemOnRetiredReturns409() {
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(retiredContext(null));

        assertErrorCode(() -> scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID),
                ScopeErrorCode.REQUEST_ITEM_RETIRED);
    }

    @Test
    @DisplayName("변경용 확인에서 동결된 검토 버전의 제외 항목이면 동결 409가 먼저 나간다")
    void requireEditableItemOnFrozenAndRetiredReturnsFrozen() {
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID))
                .thenReturn(retiredContext(OffsetDateTime.now(ZoneOffset.UTC)));

        assertErrorCode(() -> scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID),
                ScopeErrorCode.REVIEW_VERSION_FROZEN);
    }

    @Test
    @DisplayName("조회용 확인은 제외된 요청 항목도 통과한다")
    void requireItemAllowsRetired() {
        RequestItemContext retired = retiredContext(null);
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(retired);

        assertThat(scopeAccessChecker.requireItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID)).isEqualTo(retired);
        assertThat(scopeAccessChecker.requireItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID)).isEqualTo(retired);
    }

    @Test
    @DisplayName("근거 기준 조회용: 근거의 항목이 경로 프로젝트 소속이면 B 항목 정보를 돌려준다 (동결도 통과)")
    void requireItemOfEvidenceReturnsContext() {
        RequestItemContext frozen = context(PROJECT_ID, OffsetDateTime.now(ZoneOffset.UTC));
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(frozen);

        assertThat(scopeAccessChecker.requireItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID)).isEqualTo(frozen);
        verify(commonFacade, never()).assertProjectAccess(any(), any());
    }

    @Test
    @DisplayName("근거 기준: 다른 프로젝트 항목의 근거면 근거가 없는 것과 같은 404 SCOPE_EVIDENCE_NOT_FOUND")
    void requireItemOfEvidenceOfOtherProjectReturnsEvidenceNotFound() {
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(context(UUID.randomUUID(), null));

        assertErrorCode(() -> scopeAccessChecker.requireItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID),
                ScopeErrorCode.EVIDENCE_NOT_FOUND);
        assertErrorCode(() -> scopeAccessChecker.requireEditableItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID),
                ScopeErrorCode.EVIDENCE_NOT_FOUND);
    }

    @Test
    @DisplayName("근거 기준 변경용: 동결된 검토 버전이면 409")
    void requireEditableItemOfEvidenceOnFrozenReturns409() {
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID))
                .thenReturn(context(PROJECT_ID, OffsetDateTime.now(ZoneOffset.UTC)));

        assertErrorCode(() -> scopeAccessChecker.requireEditableItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID),
                ScopeErrorCode.REVIEW_VERSION_FROZEN);
    }

    @Test
    @DisplayName("근거 기준 변경용: 제외된 요청 항목의 근거면 409")
    void requireEditableItemOfEvidenceOnRetiredReturns409() {
        when(changeRequestFacade.getRequestItemContext(REQUEST_ITEM_ID)).thenReturn(retiredContext(null));

        assertErrorCode(() -> scopeAccessChecker.requireEditableItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID),
                ScopeErrorCode.REQUEST_ITEM_RETIRED);
    }

    @Test
    @DisplayName("권한 확인만: G 예외를 그대로 던진다")
    void requireProjectAccessPropagatesG() {
        doThrow(new BusinessException(GlobalErrorCode.UNAUTHORIZED))
                .when(commonFacade).assertProjectAccess(ACTOR_ID, PROJECT_ID);

        assertErrorCode(() -> scopeAccessChecker.requireProjectAccess(ACTOR_ID, PROJECT_ID),
                GlobalErrorCode.UNAUTHORIZED);
    }

    private RequestItemContext context(UUID projectId, OffsetDateTime frozenAt) {
        return new RequestItemContext(REQUEST_ITEM_ID, UUID.randomUUID(), projectId, UUID.randomUUID(),
                UUID.randomUUID(), frozenAt);
    }

    private RequestItemContext retiredContext(OffsetDateTime frozenAt) {
        return new RequestItemContext(REQUEST_ITEM_ID, UUID.randomUUID(), PROJECT_ID, UUID.randomUUID(),
                UUID.randomUUID(), frozenAt, UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC));
    }

    private void assertErrorCode(ThrowingCallable call, Object expectedCode) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expectedCode);
    }
}
