package com.weave.scope.repository;

import com.weave.scope.entity.ItemEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ItemEvidenceRepository extends JpaRepository<ItemEvidence, UUID> {

    // 같은 항목·같은 청크의 제외되지 않은 근거가 있는지 (AI·수동 출처 무관)
    boolean existsByRequestItemIdAndDocumentChunkIdAndExcludedAtIsNull(UUID requestItemId, UUID documentChunkId);

    // 분석 하나의 AI 근거 (C-04). 제외된 근거 포함, 추가 순
    List<ItemEvidence> findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(UUID aiAnalysisId);

    // 이 분석의 AI 근거가 이미 저장됐는지 (결과 처리기 중복 실행 방지)
    boolean existsByAiAnalysisId(UUID aiAnalysisId);
}
