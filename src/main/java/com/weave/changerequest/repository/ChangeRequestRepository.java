package com.weave.changerequest.repository;

import com.weave.changerequest.entity.ChangeRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface ChangeRequestRepository
        extends JpaRepository<ChangeRequest, UUID>,
        JpaSpecificationExecutor<ChangeRequest> {
}