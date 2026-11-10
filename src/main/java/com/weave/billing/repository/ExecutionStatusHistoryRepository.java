package com.weave.billing.repository;
import com.weave.billing.entity.ExecutionStatusHistory;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ExecutionStatusHistoryRepository extends JpaRepository<ExecutionStatusHistory, UUID> {}
