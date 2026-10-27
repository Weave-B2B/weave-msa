package com.weave.estimate.repository;

import com.weave.estimate.entity.EstimateLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface EstimateLineRepository extends JpaRepository<EstimateLine, UUID> {
}
