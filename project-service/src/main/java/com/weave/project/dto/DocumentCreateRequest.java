package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.DocumentSubtype;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A-12 문서 등록 (첫 버전) — 화면 "문서추가". 문서 코드는 서버가 발급한다.
 *
 * @param documentApprovalStatus 비우면 DRAFT (화면 "검토 중")
 * @param documentEffectiveDate  화면 "기준 적용일"
 * @param baselineApply          즉시 기준선 편입은 지원하지 않으므로 null로 전달
 */
public record DocumentCreateRequest(
        @NotBlank @Size(max = 500) String documentTitle,
        @NotNull DocumentType documentType,
        DocumentSubtype documentSubtype,
        @NotNull UUID fileObjectId,
        DocumentApprovalStatus documentApprovalStatus,
        LocalDate documentEffectiveDate,
        @Size(max = 1000) String versionNote,
        @Valid BaselineApplyRequest baselineApply
) {
    public DocumentCreateRequest(String title, DocumentType type, UUID fileId, DocumentApprovalStatus status,
                                 LocalDate effectiveDate, BaselineApplyRequest baseline,
                                 DocumentSubtype subtype, String note) {
        this(title, type, subtype, fileId, status, effectiveDate, note, baseline);
    }
    public DocumentCreateRequest(String title, DocumentType type, UUID fileId, DocumentApprovalStatus status,
                                 LocalDate effectiveDate, BaselineApplyRequest baseline) {
        this(title, type, null, fileId, status, effectiveDate, null, baseline);
    }
}
