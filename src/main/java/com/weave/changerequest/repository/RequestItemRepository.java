package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Collection;

public interface RequestItemRepository extends JpaRepository<RequestItem, UUID> {
    long countByReviewVersionReviewVersionIdAndRequestItemIdIn(UUID reviewVersionId, Collection<UUID> ids);
}
