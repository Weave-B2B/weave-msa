package com.weave.estimate.repository;

import com.weave.estimate.entity.EstimateLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface EstimateLineRepository extends JpaRepository<EstimateLine, UUID> {
    List<EstimateLine> findByRequestItemId(UUID requestItemId);
    List<EstimateLine> findByRequestItemIdIn(Collection<UUID> requestItemIds);
    List<EstimateLine> findByRequestItemIdInAndEstimateStatus(Collection<UUID> requestItemIds, String estimateStatus);
    void deleteByRequestItemIdIn(Collection<UUID> requestItemIds);
    void deleteByRequestItemIdInAndEstimateStatus(Collection<UUID> requestItemIds, String estimateStatus);
    boolean existsByRequestItemIdInAndEstimateStatus(Collection<UUID> requestItemIds, String estimateStatus);
    boolean existsByRequestItemId(UUID requestItemId);
}
