package com.weave.project.repository;

import com.weave.project.entity.RoleRate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RoleRateRepository extends JpaRepository<RoleRate, UUID> {
}
