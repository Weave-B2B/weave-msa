package com.weave.project.repository;

import com.weave.project.entity.DocumentReviewFinding;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentReviewFindingRepository extends JpaRepository<DocumentReviewFinding, UUID> {

    List<DocumentReviewFinding> findByDocumentReviewIdOrderByFindingNoAsc(UUID documentReviewId);

    Optional<DocumentReviewFinding> findByDocumentReviewFindingIdAndDocumentReviewId(UUID findingId, UUID documentReviewId);

    boolean existsByDocumentReviewId(UUID documentReviewId);
}
