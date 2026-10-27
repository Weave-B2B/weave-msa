package com.weave.changerequest.repository;

import com.weave.changerequest.entity.RequestSource;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RequestSourceRepository extends JpaRepository<RequestSource, UUID> {
}
