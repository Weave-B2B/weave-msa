package com.weave.project.repository;

import com.weave.project.entity.FileObject;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface FileObjectRepository extends JpaRepository<FileObject, UUID> {
}
