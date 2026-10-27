package com.weave.project.repository;

import com.weave.project.entity.BaselineDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface BaselineDocumentRepository extends JpaRepository<BaselineDocument, UUID> {
}
