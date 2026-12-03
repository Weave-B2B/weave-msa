package com.weave.scope.repository;

import com.weave.scope.entity.ItemEvidence;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;

import java.util.List;
import java.util.UUID;

public interface ItemEvidenceRepository extends JpaRepository<ItemEvidence, UUID> {

    // 같은 항목·같은 청크의 제외되지 않은 근거가 있는지 (AI·수동 출처 무관)
    boolean existsByRequestItemIdAndDocumentChunkIdAndExcludedAtIsNull(UUID requestItemId, UUID documentChunkId);

    // 분석 하나의 AI 근거 (C-04). 제외된 근거 포함, 추가 순
    List<ItemEvidence> findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(UUID aiAnalysisId);

    // 이 분석의 AI 근거가 이미 저장됐는지 (결과 처리기 중복 실행 방지)
    boolean existsByAiAnalysisId(UUID aiAnalysisId);

    /**
     * 문서 버전들의 청크를 근거로 쓴 AI 근거 (#127). 제외된 근거·은퇴한 항목은 뺀다.
     * 열: change_request_id, cr_number, change_request_title, review_version_id, request_item_id, content,
     *     ai_analysis_id, label, document_chunk_id, quote
     * document_chunk는 project 소유이므로 change 스키마에서 조인하지 않는다.
     */
    @Query(value = """
            SELECT cr.change_request_id, cr.cr_number, cr.change_request_title, rv.review_version_id,
                   ri.request_item_id, ri.content, ie.ai_analysis_id,
                   (SELECT a ->> 'label' FROM jsonb_array_elements(COALESCE(aa.result -> 'assessments', '[]'::jsonb)) a
                     WHERE a ->> 'item_id' = ri.request_item_id::text LIMIT 1) AS label,
                   ie.document_chunk_id, ie.quote
              FROM item_evidence ie
              JOIN request_item ri ON ri.request_item_id = ie.request_item_id
              JOIN review_version rv ON rv.review_version_id = ri.review_version_id
              JOIN change_request cr ON cr.change_request_id = rv.change_request_id
              LEFT JOIN ai_analysis aa ON aa.ai_analysis_id = ie.ai_analysis_id
             WHERE ie.document_chunk_id IN (:chunkIds)
               AND cr.project_id = :projectId
               AND cr.deleted_at IS NULL
               AND ie.evidence_origin = 'AI' AND ie.excluded_at IS NULL AND ri.retired_at IS NULL
             ORDER BY cr.cr_number, ri.request_item_id, ie.document_chunk_id
            """, nativeQuery = true)
    List<Object[]> findAiJudgmentRefs(@Param("projectId") UUID projectId, @Param("chunkIds") Collection<UUID> chunkIds);
}
