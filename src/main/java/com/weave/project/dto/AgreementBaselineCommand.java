package com.weave.project.dto;

import java.time.LocalDate;
import java.util.UUID;

/**
 * ProjectFacade.createBaselineFromAgreement 입력 (E 최종 합의 후 A-18 기준선 생성).
 * 새 기준선 = 현재 기준선 문서 + 변경합의서 문서 버전 (같은 문서의 이전 버전은 교체).
 */
public record AgreementBaselineCommand(
        UUID projectId,
        /** E가 합의할 때 본 기준선. 지금 활성 기준선과 다르면 PROJECT_BASELINE_OUTDATED. 기준선이 없었으면 null */
        UUID previousBaselineId,
        UUID changeAgreementId,
        /** 변경합의서 문서 버전 (A에 등록된 승인 상태의 버전) */
        UUID agreementDocumentVersionId,
        LocalDate baselineEffectiveDate,
        String changeReason,
        UUID requestedBy
) {
}
