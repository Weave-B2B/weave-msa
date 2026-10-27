package com.weave.changerequest.repository;

import com.weave.changerequest.entity.ReviewVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ReviewVersionRepository extends JpaRepository<ReviewVersion, UUID> {
}
