package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RequestItemRepository extends JpaRepository<RequestItem, UUID> {
}
