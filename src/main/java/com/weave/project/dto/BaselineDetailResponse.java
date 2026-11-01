package com.weave.project.dto;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.ProcessingStatus;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** A-15 currentBaseline / A-17 기준선 상세 */
public record BaselineDetailResponse(
        UUID baselineId,
        Integer baselineVersionNo,
        BaselineStatus baselineStatus,
        LocalDate baselineEffectiveDate,
        String changeReason,
        OffsetDateTime createdAt,
        UUID createdBy,
        List<BaselineDocumentResponse> documents
) {
    public static BaselineDetailResponse of(Baseline b, List<BaselineDocumentResponse> documents) {
        return new BaselineDetailResponse(b.getBaselineId(), b.getBaselineVersionNo(), b.getBaselineStatus(),
                b.getBaselineEffectiveDate(), b.getChangeReason(), b.getCreatedAt(), b.getCreatedBy(), documents);
    }

    /** latestDocumentVersionNo > documentVersionNo 이면 기준선에 없는 새 버전이 있다는 뜻 */
    public record BaselineDocumentResponse(
            UUID documentId,
            String documentTitle,
            DocumentType documentType,
            UUID documentVersionId,
            Integer documentVersionNo,
            Integer latestDocumentVersionNo,
            LocalDate documentEffectiveDate,
            ProcessingStatus processingStatus
    ) {
    }
}
