package com.weave.changerequest.integration;

import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisSubjectProjectResolver;
import com.weave.global.exception.BusinessException;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * B(변경 요청) 분석의 소유 프로젝트를 B Facade로 확인한다.
 * G(common.ai)는 changerequest의 entity/repository를 직접 쓰지 않는다.
 */
@Component
@Primary
@RequiredArgsConstructor
public class ChangeRequestAiAnalysisSubjectResolver implements AiAnalysisSubjectProjectResolver {

    /** review_version을 분석 대상으로 쓰는 analysis_type. 문서 검토(DOC_REVIEW)는 A가 소유한다. */
    private static final Set<String> REVIEW_VERSION_SUBJECT_TYPES = Set.of("DECOMPOSITION", "SCOPE", "IMPACT",
            "PROPOSAL_DRAFT");

    private final ChangeRequestFacade changeRequestFacade;

    @Override
    public boolean supports(String subjectType) {
        return subjectType != null && REVIEW_VERSION_SUBJECT_TYPES.contains(subjectType.trim().toUpperCase());
    }

    @Override
    public UUID resolveProjectId(UUID subjectId) {
        try {
            return changeRequestFacade.getReviewContext(subjectId).projectId();
        } catch (BusinessException e) {
            // 존재하지 않는 review_version — 호출한 쪽이 404로 처리한다.
            return null;
        }
    }
}
