package com.weave.project.repository;

import com.weave.project.entity.Baseline;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface BaselineRepository extends JpaRepository<Baseline, UUID> {
}
