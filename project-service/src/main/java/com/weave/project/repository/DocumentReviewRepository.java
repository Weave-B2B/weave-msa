package com.weave.project.repository;

import com.weave.project.entity.DocumentReview;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentReviewRepository extends JpaRepository<DocumentReview, UUID> {

    Optional<DocumentReview> findByDocumentReviewIdAndProjectId(UUID documentReviewId, UUID projectId);

    /** 같은 대상 조합의 실행 (최근 순) — 실행 중 확인·결과 재사용 */
    List<DocumentReview> findByProjectIdAndTargetKeyOrderByRequestedAtDesc(UUID projectId, String targetKey);

    List<DocumentReview> findTop20ByProjectIdOrderByRequestedAtDesc(UUID projectId);

    Optional<DocumentReview> findByAiAnalysisId(UUID aiAnalysisId);
}
