package com.weave.common.repository;

import com.weave.common.entity.AuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AuditEventRepository extends JpaRepository<AuditEvent, java.util.UUID>,
        JpaSpecificationExecutor<AuditEvent> {
}
