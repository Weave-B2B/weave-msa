package com.weave.estimate.repository;

import com.weave.estimate.entity.EstimateCalculationSnapshot;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EstimateCalculationSnapshotRepository extends JpaRepository<EstimateCalculationSnapshot, Long> {
    @org.springframework.data.jpa.repository.Query(value="select * from estimate_calculation_snapshot where review_version_id=:review order by sequence_id desc limit 1 for update",nativeQuery=true)
    Optional<EstimateCalculationSnapshot> lockLatest(@org.springframework.data.repository.query.Param("review") UUID review);

    Optional<EstimateCalculationSnapshot> findFirstByReviewVersionIdOrderBySequenceIdDesc(UUID reviewVersionId);
}
