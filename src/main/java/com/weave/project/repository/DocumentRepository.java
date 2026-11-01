package com.weave.project.repository;

import com.weave.project.entity.Document;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.DocumentType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentRepository extends JpaRepository<Document, UUID> {

    Optional<Document> findByDocumentIdAndProject(UUID documentId, Project project);

    List<Document> findByProject(Project project);

    Page<Document> findByProject(Project project, Pageable pageable);

    Page<Document> findByProjectAndDocumentType(Project project, DocumentType documentType, Pageable pageable);
}
