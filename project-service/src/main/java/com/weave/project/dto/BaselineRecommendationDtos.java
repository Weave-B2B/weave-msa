package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.JudgmentRole;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 기준선 AI 추천 (weave-frontend/docs/baseline-ai-recommend.md). 저장하지 않는다 — 화면이 고쳐서 기존 저장 API(A-18)로 확정한다 */
public final class BaselineRecommendationDtos {

    private BaselineRecommendationDtos() {
    }

    /** 사용중 / 추가 / 교체 / 제외(지금 기준선에서 빠짐) / 후보(넣지 않은 후보) */
    /** 추천 요청 — documentIds가 있으면 그 문서만 AI가 읽는다 (직접 넣은 문서·새로 올라온 문서) */
    public record RecommendRequest(@jakarta.validation.constraints.Size(max = 40) List<UUID> documentIds) {
        public java.util.Set<UUID> documentIdSet() {
            return documentIds == null ? java.util.Set.of() : new java.util.HashSet<>(documentIds);
        }
    }

    public enum Mark { KEEP, ADD, REPLACE, EXCLUDE, CANDIDATE }

    public record Row(
            Mark mark,
            UUID documentId,
            UUID documentVersionId,
            Integer versionNo,
            /** 교체일 때 지금 기준선의 버전 */
            Integer fromVersionNo,
            String title,
            String documentCode,
            DocumentType documentType,
            String documentSubtype,
            String subtypeLabel,
            String subtypeGroup,
            JudgmentRole role,
            String processingStatus,
            String reason,
            boolean needsCheck,
            String checkReason,
            /** 넣지 않은 후보의 묶음: CHECK(확인 필요)·NOT_AGREED(합의 전·초안)·REFERENCE(참고 자료)·OTHER_PROJECT(다른 프로젝트)·WAITING(읽는 중) */
            String candidateGroup,
            /** AI가 표지에서 읽은 프로젝트 이름 (다른 프로젝트 묶음용) */
            String coverProject,
            /** AI가 표지에서 읽은 것 — 같은 프로젝트(yes/no/unclear)·합의 여부·효력일 (문서 정보 패널) */
            String sameProject,
            String agreed,
            LocalDate coverEffectiveDate,
            /** AI가 표지 글자를 읽었는지 (false면 원문이 없거나 읽지 못함) */
            Boolean coverRead
    ) {
        public Row(Mark mark, UUID documentId, UUID documentVersionId, Integer versionNo, Integer fromVersionNo, String title, String documentCode,
                   DocumentType documentType, String documentSubtype, String subtypeLabel, String subtypeGroup, JudgmentRole role,
                   String processingStatus, String reason, boolean needsCheck, String checkReason) {
            this(mark, documentId, documentVersionId, versionNo, fromVersionNo, title, documentCode, documentType, documentSubtype, subtypeLabel,
                    subtypeGroup, role, processingStatus, reason, needsCheck, checkReason, null, null, null, null, null, null);
        }

        public Row grouped(String group, String project) {
            return new Row(mark, documentId, documentVersionId, versionNo, fromVersionNo, title, documentCode, documentType, documentSubtype, subtypeLabel,
                    subtypeGroup, role, processingStatus, reason, needsCheck, checkReason, group, project, sameProject, agreed, coverEffectiveDate, coverRead);
        }

        public Row withCover(String same, String agreedState, LocalDate date, String project, Boolean read) {
            return new Row(mark, documentId, documentVersionId, versionNo, fromVersionNo, title, documentCode, documentType, documentSubtype, subtypeLabel,
                    subtypeGroup, role, processingStatus, reason, needsCheck, checkReason, candidateGroup, coverProject != null ? coverProject : project,
                    same, agreedState, date, read);
        }
    }

    public record RecommendationResponse(
            UUID baseBaselineId,
            Integer baseBaselineNo,
            /** 포함할 문서 (사용중·추가·교체) */
            List<Row> included,
            /** 지금 기준선에서 빠지는 문서 */
            List<Row> excluded,
            /** AI가 보고도 넣지 않은 문서 */
            List<Row> candidates,
            /** 빠진 종류 경고 */
            List<String> missing,
            String summary,
            LocalDate suggestedEffectiveDate,
            String effectiveDateReason,
            /** 지금 기준선과 달라진 점이 없음 */
            boolean unchanged,
            /** AI 판단을 못 해서 규칙만으로 만든 추천 */
            boolean aiAvailable,
            com.fasterxml.jackson.databind.JsonNode masking
    ) {
        public RecommendationResponse withMasking(com.fasterxml.jackson.databind.JsonNode report) {
            return new RecommendationResponse(baseBaselineId, baseBaselineNo, included, excluded, candidates,
                    missing, summary, suggestedEffectiveDate, effectiveDateReason, unchanged, aiAvailable, report);
        }
    }
}
