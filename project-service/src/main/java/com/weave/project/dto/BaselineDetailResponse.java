package com.weave.project.dto;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentRoleDisplay;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.JudgmentRole;
import com.weave.project.entity.enums.ProcessingStatus;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** A-15 currentBaseline / A-17 기준선 상세 — 화면 "#N" 제목과 기준 문서 표 */
public record BaselineDetailResponse(
        UUID baselineId,
        Integer baselineVersionNo,
        BaselineStatus baselineStatus,
        LocalDate baselineEffectiveDate,
        String changeReason,
        UUID changeAgreementId,
        OffsetDateTime createdAt,
        UUID createdBy,
        OffsetDateTime endedAt,
        List<BaselineDocumentResponse> documents,
        int totalDocumentCount,
        int searchableDocumentCount,
        int failedDocumentCount
) {
    public static BaselineDetailResponse of(Baseline b, List<BaselineDocumentResponse> documents) {
        int total = documents.size();
        int searchable = (int) documents.stream()
                .filter(d -> d.processingStatus() == ProcessingStatus.READY)
                .count();
        int failed = (int) documents.stream()
                .filter(d -> d.processingStatus() == ProcessingStatus.FAILED)
                .count();
        return new BaselineDetailResponse(b.getBaselineId(), b.getBaselineVersionNo(), b.getBaselineStatus(),
                b.getBaselineEffectiveDate(), b.getChangeReason(), b.getChangeAgreementId(), b.getCreatedAt(),
                b.getCreatedBy(), b.getEndedAt(), documents, total, searchable, failed);
    }

    /**
     * 기준 문서 한 줄 — 화면 열: 기준 문서 / 문서 유형 / 버전 / 판단 역할 / 등록일.
     * latestDocumentVersionNo > documentVersionNo 이면 기준선에 없는 새 버전이 있다는 뜻.
     */
    public record BaselineDocumentResponse(
            UUID documentId,
            String documentTitle,
            String documentCode,
            DocumentType documentType,
            UUID documentVersionId,
            Integer documentVersionNo,
            Integer latestDocumentVersionNo,
            DocumentApprovalStatus documentApprovalStatus,
            JudgmentRole judgmentRole,
            /** 화면 표시: 기준 적용 / 검토 중 / 참고 */
            DocumentRoleDisplay roleDisplay,
            LocalDate documentEffectiveDate,
            /** 등록일 (이 버전을 등록한 시각) */
            OffsetDateTime registeredAt,
            ProcessingStatus processingStatus,
            /** 이 문서를 넣은 근거 한 줄 (기준선 AI 추천 이후). 예전 기준선은 null */
            String selectionReason
    ) {
        public BaselineDocumentResponse(UUID documentId, String documentTitle, String documentCode, DocumentType documentType,
                                        UUID documentVersionId, Integer documentVersionNo, Integer latestDocumentVersionNo,
                                        DocumentApprovalStatus documentApprovalStatus, JudgmentRole judgmentRole,
                                        DocumentRoleDisplay roleDisplay, LocalDate documentEffectiveDate,
                                        OffsetDateTime registeredAt, ProcessingStatus processingStatus) {
            this(documentId, documentTitle, documentCode, documentType, documentVersionId, documentVersionNo,
                    latestDocumentVersionNo, documentApprovalStatus, judgmentRole, roleDisplay, documentEffectiveDate,
                    registeredAt, processingStatus, null);
        }
    }
}
