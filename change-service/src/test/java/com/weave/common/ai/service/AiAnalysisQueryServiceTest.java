package com.weave.common.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dispatch.AiAnalysisDispatcherSelector;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.ai.facade.AiAnalysisSubjectProjectResolver;
import com.weave.common.ai.exception.AiAnalysisErrorCode;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** G-17 조회 인가: 분석 대상 유형별 프로젝트 확인 후 권한 검사. G-12 재시도도 같은 인가를 재사용한다. */
class AiAnalysisQueryServiceTest {

    private final AiAnalysisFacade aiAnalysisFacade = mock(AiAnalysisFacade.class);
    private final ChangeIdentityGateway commonFacade = mock(ChangeIdentityGateway.class);
    private final AiAnalysisDispatcherSelector dispatcherSelector = mock(AiAnalysisDispatcherSelector.class);
    private final AiAnalysisSubjectProjectResolver changeRequestResolver = mock(AiAnalysisSubjectProjectResolver.class);
    private final AiAnalysisSubjectProjectResolver documentReviewResolver = mock(
            AiAnalysisSubjectProjectResolver.class);
    private final AiAnalysisQueryService service = new AiAnalysisQueryService(
            aiAnalysisFacade, commonFacade, dispatcherSelector, List.of(changeRequestResolver, documentReviewResolver));

    private UUID analysisId;
    private UUID memberId;
    private UUID subjectId;
    private UUID projectId;

    @BeforeEach
    void setUp() {
        analysisId = UUID.randomUUID();
        memberId = UUID.randomUUID();
        subjectId = UUID.randomUUID();
        projectId = UUID.randomUUID();
    }

    @Test
    void changeRequestAnalysisIsCheckedAgainstItsReviewVersionProject() {
        AiAnalysisView view = view("SCOPE");
        when(aiAnalysisFacade.getAnalysis(analysisId)).thenReturn(view);
        when(changeRequestResolver.supports("SCOPE")).thenReturn(true);
        when(changeRequestResolver.resolveProjectId(subjectId)).thenReturn(projectId);

        assertSame(view, service.getAnalysisForCompanyMember(analysisId, memberId));
        verify(commonFacade).assertAiAnalysisReadAccess(memberId, projectId);
    }

    @Test
    void documentReviewAnalysisIsCheckedAgainstDocumentReviewProject() {
        AiAnalysisView view = view("DOC_REVIEW");
        when(aiAnalysisFacade.getAnalysis(analysisId)).thenReturn(view);
        when(documentReviewResolver.supports("DOC_REVIEW")).thenReturn(true);
        when(documentReviewResolver.resolveProjectId(subjectId)).thenReturn(projectId);

        service.getAnalysisForCompanyMember(analysisId, memberId);
        verify(commonFacade).assertAiAnalysisReadAccess(memberId, projectId);
    }

    @Test
    void unknownSubjectTypeIsDeniedWithNotFound() {
        when(aiAnalysisFacade.getAnalysis(analysisId)).thenReturn(view("UNKNOWN"));
        // 프로젝트를 확인하지 못하면 어떤 프로젝트도 아닌 null로 권한 검사에 넘겨 404로 끝난다.
        org.mockito.Mockito.doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND))
                .when(commonFacade).assertAiAnalysisReadAccess(memberId, null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.getAnalysisForCompanyMember(analysisId, memberId));
        assertEquals(GlobalErrorCode.NOT_FOUND, e.getErrorCode());
        verify(commonFacade).assertAiAnalysisReadAccess(memberId, null);
    }

    @Test
    void missingSubjectProjectIsDeniedWithNotFound() {
        when(aiAnalysisFacade.getAnalysis(analysisId)).thenReturn(view("SCOPE"));
        when(changeRequestResolver.supports("SCOPE")).thenReturn(true);
        when(changeRequestResolver.resolveProjectId(subjectId)).thenReturn(null);
        org.mockito.Mockito.doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND))
                .when(commonFacade).assertAiAnalysisReadAccess(memberId, null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.getAnalysisForCompanyMember(analysisId, memberId));
        assertEquals(GlobalErrorCode.NOT_FOUND, e.getErrorCode());
        verify(commonFacade).assertAiAnalysisReadAccess(memberId, null);
    }

    @Test
    void missingCompanyMemberContextIsUnauthorizedAndDoesNotLoadAnalysis() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.getAnalysisForCompanyMember(analysisId, null));
        assertEquals(GlobalErrorCode.UNAUTHORIZED, e.getErrorCode());
        verify(aiAnalysisFacade, never()).getAnalysis(any());
    }

    private AiAnalysisView view(String analysisType) {
        OffsetDateTime now = OffsetDateTime.now();
        return new AiAnalysisView(analysisId, subjectId, analysisType, "FAILED",
                JsonNodeFactory.instance.objectNode(), null, "MODEL_TIMEOUT", true, memberId, now, now);
    }

    // --- G-12 ---

    @Test
    void retryAllowedAnalysisRequeuesSameRow() {
        readable(view("SCOPE"));
        when(dispatcherSelector.supports("SCOPE")).thenReturn(true);
        AiJobView job = new AiJobView(analysisId, "QUEUED");
        when(aiAnalysisFacade.retry(analysisId)).thenReturn(job);

        assertSame(job, service.retryAnalysis(analysisId, memberId));
        verify(commonFacade).assertAiAnalysisReadAccess(memberId, projectId);
        verify(aiAnalysisFacade).retry(analysisId);
    }

    @Test
    void retryRejectedWhenStatusIsNotFailed() {
        AiAnalysisView completed = new AiAnalysisView(analysisId, subjectId, "SCOPE", "COMPLETED",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(), null, false,
                memberId, OffsetDateTime.now(), OffsetDateTime.now());
        readable(completed);

        BusinessException e = assertThrows(BusinessException.class, () -> service.retryAnalysis(analysisId, memberId));
        assertEquals(AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE, e.getErrorCode());
        verify(aiAnalysisFacade, never()).retry(any());
    }

    @Test
    void retryRejectedWhenFailureIsNotRetryable() {
        AiAnalysisView notRetryable = new AiAnalysisView(analysisId, subjectId, "SCOPE", "FAILED",
                JsonNodeFactory.instance.objectNode(), null, "BAD_INPUT", false, memberId, OffsetDateTime.now(), OffsetDateTime.now());
        readable(notRetryable);

        BusinessException e = assertThrows(BusinessException.class, () -> service.retryAnalysis(analysisId, memberId));
        assertEquals(AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE, e.getErrorCode());
        verify(aiAnalysisFacade, never()).retry(any());
    }

    @Test
    void retryRejectedWhenAiServerDoesNotAcceptType() {
        readable(view("DOC_REVIEW"));
        when(dispatcherSelector.supports("DOC_REVIEW")).thenReturn(false);

        BusinessException e = assertThrows(BusinessException.class, () -> service.retryAnalysis(analysisId, memberId));
        assertEquals(AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE, e.getErrorCode());
        verify(aiAnalysisFacade, never()).retry(any());
    }

    @Test
    void retryOnOtherProjectsAnalysisIsHiddenByAccessCheck() {
        // 권한 검사는 getAnalysisForCompanyMember와 공통 경로(requireReadableAnalysis)를 쓴다.
        when(aiAnalysisFacade.getAnalysis(analysisId)).thenReturn(view("SCOPE"));
        when(changeRequestResolver.supports("SCOPE")).thenReturn(true);
        when(changeRequestResolver.resolveProjectId(subjectId)).thenReturn(projectId);
        org.mockito.Mockito.doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND))
                .when(commonFacade).assertAiAnalysisReadAccess(memberId, projectId);

        BusinessException e = assertThrows(BusinessException.class, () -> service.retryAnalysis(analysisId, memberId));
        assertEquals(GlobalErrorCode.NOT_FOUND, e.getErrorCode());
        verify(aiAnalysisFacade, never()).retry(any());
    }

    private void readable(AiAnalysisView view) {
        when(aiAnalysisFacade.getAnalysis(analysisId)).thenReturn(view);
        when(changeRequestResolver.supports(view.analysisType())).thenReturn(
                !"DOC_REVIEW".equals(view.analysisType()));
        when(changeRequestResolver.resolveProjectId(subjectId)).thenReturn(projectId);
        when(documentReviewResolver.supports("DOC_REVIEW")).thenReturn(true);
        when(documentReviewResolver.resolveProjectId(subjectId)).thenReturn(projectId);
    }
}
