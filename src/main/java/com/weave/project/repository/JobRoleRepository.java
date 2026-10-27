package com.weave.project.repository;

import com.weave.project.entity.JobRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JobRoleRepository extends JpaRepository<JobRole, UUID> {
}
