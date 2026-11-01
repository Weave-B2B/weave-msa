package com.weave.project.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/** ProjectFacade.createBaselineFromAgreement 결과 */
public record BaselineCreationResult(
        UUID baselineId,
        int baselineVersionNo,
        UUID previousBaselineId,
        /** 새 기준선에 들어간 변경합의서 문서 버전 */
        UUID documentVersionId,
        OffsetDateTime createdAt
) {
}
