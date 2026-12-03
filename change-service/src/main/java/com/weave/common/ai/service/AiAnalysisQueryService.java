package com.weave.common.ai.service;

import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dispatch.AiAnalysisDispatcherSelector;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.ai.facade.AiAnalysisSubjectProjectResolver;
import com.weave.common.ai.exception.AiAnalysisErrorCode;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * G-17: 로그인 사용자가 해당 AI 분석 대상 프로젝트를 볼 수 있을 때만 조회를 허용한다.
 * G-12: 같은 권한 검사 뒤 재시도 가능한 FAILED 분석을 QUEUED로 되돌려 다시 보낸다.
 * 권한 확인을 먼저 하고, 권한이 없거나 대상을 찾지 못하면 존재를 숨기기 위해 같은 404로 응답한다.
 */
@Service
@RequiredArgsConstructor
public class AiAnalysisQueryService {

    private final AiAnalysisFacade aiAnalysisFacade;
    private final ChangeIdentityGateway commonFacade;
    private final AiAnalysisDispatcherSelector dispatcherSelector;
    private final List<AiAnalysisSubjectProjectResolver> subjectProjectResolvers;

    @Transactional(readOnly = true)
    public AiAnalysisView getAnalysisForCompanyMember(UUID aiAnalysisId, UUID companyMemberId) {
        return requireReadableAnalysis(aiAnalysisId, companyMemberId);
    }

    /**
     * G-12: 재시도 가능한 FAILED 분석을 같은 분석 행으로 다시 QUEUED 처리하고 커밋 후 재발행한다.
     * AI 서버가 받지 않는 유형을 QUEUED로 만들면 아무도 처리하지 않아 멈추므로 409로 거부한다.
     */
    @Transactional
    public AiJobView retryAnalysis(UUID aiAnalysisId, UUID companyMemberId) {
        AiAnalysisView analysis = requireReadableAnalysis(aiAnalysisId, companyMemberId);
        commonFacade.assertProjectNotReadOnly(companyMemberId, resolveSubjectProjectId(analysis.analysisType(), analysis.reviewVersionId()));
        if (!"FAILED".equals(analysis.analysisStatus()) || !analysis.retryable()) {
            throw new BusinessException(AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE);
        }
        if (!dispatcherSelector.supports(analysis.analysisType())) {
            throw new BusinessException(AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE, "AI 서버가 처리하지 않는 분석 유형이라 재시도할 수 없습니다.");
        }
        return aiAnalysisFacade.retry(aiAnalysisId);
    }

    private AiAnalysisView requireReadableAnalysis(UUID aiAnalysisId, UUID companyMemberId) {
        if (companyMemberId == null)
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        if (aiAnalysisId == null)
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "aiAnalysisId는 필수입니다.");
        // 권한 확인 전에는 분석 결과·입력을 응답하지 않는다.
        AiAnalysisView analysis = aiAnalysisFacade.getAnalysis(aiAnalysisId);
        UUID projectId = resolveSubjectProjectId(analysis.analysisType(), analysis.reviewVersionId());
        commonFacade.assertAiAnalysisReadAccess(companyMemberId, projectId);
        return analysis;
    }

    /** 분석 대상 유형별로 소유 프로젝트를 확인한다. 알 수 없는 대상이면 null(권한 없음으로 처리). */
    private UUID resolveSubjectProjectId(String subjectType, UUID subjectId) {
        if (subjectType == null || subjectId == null)
            return null;
        return subjectProjectResolvers.stream()
                .filter(resolver -> resolver.supports(subjectType))
                .findFirst()
                .map(resolver -> resolver.resolveProjectId(subjectId))
                .orElse(null);
    }
}
