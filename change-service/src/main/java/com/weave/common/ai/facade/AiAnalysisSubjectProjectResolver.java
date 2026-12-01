package com.weave.common.ai.facade;

import java.util.UUID;

/**
 * AI 분석 대상(ai_analysis.review_version_id)의 소유 프로젝트를 파트 경계를 지켜 확인한다.
 * ai_analysis.review_version_id는 외래키가 없는 '분석 대상 ID'라서:
 * - B(변경 요청) 분석은 review_version이 소유 프로젝트를 가지므로 B가 확인하고,
 * - A(문서 검토) 분석은 리뷰 행이 소유 프로젝트를 가지므로 A가 확인한다.
 * G는 다른 파트의 entity/repository를 직접 쓰지 않는다. 구현은 각 파트의 facade/integration에 둔다.
 */
public interface AiAnalysisSubjectProjectResolver {

    /** @param subjectType ai_analysis.analysis_type */
    boolean supports(String subjectType);

    /** @return 대상의 프로젝트 ID. 대상을 찾지 못하면 null */
    UUID resolveProjectId(UUID subjectId);
}
