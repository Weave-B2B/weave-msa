package com.weave.scope.analysis;

import com.weave.scope.dto.AiScopeLabel;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * AI 범위 분석 결과(ai_analysis.result, Agent2Output)에서 C가 쓰는 부분
 *
 * JSON은 ScopeAnalysisResultReader만 읽고, C의 다른 코드는 이 객체만 쓴다 (AI 스키마가 바뀌면 Reader만 고친다)
 */
public record ScopeAnalysisResult(
        // READY_FOR_REVIEW / NEEDS_INPUT / ERROR
        String status,
        // 요청 항목마다 1건 (결과 순서 유지)
        List<Assessment> assessments,
        // 확인 질문(questions[].item_ids)이 가리키는 항목
        Set<UUID> questionedItemIds
) {

    public record Assessment(
            UUID requestItemId,
            AiScopeLabel label,
            String rationale,
            // strong / medium / none / interpretation_needed, 없으면 null
            String evidenceLevel,
            List<String> missingInfo,
            List<String> uncertainties,
            // APPROVED_CHANGE일 때 변경합의서 참조
            String approvedChangeRef,
            List<Evidence> evidence
    ) {
    }

    public record Evidence(
            // AI 문서 ID·버전 (BE document_version_id 문자열)
            String docId,
            String docVersion,
            // 조항 (A 청크의 paragraph_ref)
            String sectionId,
            Integer page,
            String quote,
            // basis / policy / superseding / context
            String role,
            // direct / indirect / not_mentioned
            String matchType,
            // AI 인용 검증 결과. 모르면 null
            Boolean verified,
            // 안정적인 위치. AI 색인 청크면 "chunk:<document_chunk_id>"
            String locator
    ) {
        static final String CHUNK_PREFIX = "chunk:";

        /** locator가 "chunk:<uuid>"면 그 청크 ID */
        public java.util.Optional<UUID> chunkId() {
            if (locator == null || !locator.startsWith(CHUNK_PREFIX)) {
                return java.util.Optional.empty();
            }
            try {
                return java.util.Optional.of(UUID.fromString(locator.substring(CHUNK_PREFIX.length())));
            } catch (IllegalArgumentException e) {
                return java.util.Optional.empty();
            }
        }
    }
}
