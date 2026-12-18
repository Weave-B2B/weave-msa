package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentSubtype;
import com.weave.project.entity.enums.DocumentType;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.UUID;

/** 문서 자동 등록 판단 — 화면이 파일을 올린 뒤 등록 전에 요청한다 (weave-frontend docs/document-auto-register.md) */
public final class DocumentRegistrationJudgmentDtos {

    private DocumentRegistrationJudgmentDtos() {
    }

    public record JudgeRequest(@NotNull UUID fileObjectId) {
    }

    public enum Status { JUDGED, FAILED }

    public enum Link { NEW, NEW_VERSION, SAME_AS_EXISTING }

    /**
     * @param needsReview     확신 낮음·판단 실패면 true. 화면은 판단을 적용하되 "확인 필요"로 표시한다
     * @param draftOrUnapproved 표지의 초안·미승인 표시. 등록은 막지 않고 경고만 한다
     * @param versionLabel    표지에 적힌 버전(예: 3.0). 저장 버전 번호는 서버가 매긴다
     * @param docNumber       표지의 문서번호(서버 문서 코드와 다를 수 있다)
     */
    public record JudgmentResponse(
            UUID fileObjectId,
            Status status,
            DocumentSubtype documentSubtype,
            DocumentType documentType,
            String subtypeGroup,
            String subtypeLabel,
            boolean subtypeConfident,
            String documentTitle,
            String docNumber,
            String versionLabel,
            LocalDate documentEffectiveDate,
            boolean draftOrUnapproved,
            String draftEvidence,
            Link link,
            UUID linkDocumentId,
            String linkDocumentTitle,
            boolean linkConfident,
            boolean needsReview,
            boolean scanned,
            String reason,
            String message,
            com.fasterxml.jackson.databind.JsonNode masking
    ) {
        public static JudgmentResponse failed(UUID fileObjectId, String filename, String message) {
            return new JudgmentResponse(fileObjectId, Status.FAILED, DocumentSubtype.UNCLASSIFIED, DocumentType.OTHER,
                    DocumentSubtype.UNCLASSIFIED.group(), DocumentSubtype.UNCLASSIFIED.label(), false,
                    filename, null, null, null, false, null, Link.NEW, null, null, false, true, false, null, message, null);
        }
    }
}
