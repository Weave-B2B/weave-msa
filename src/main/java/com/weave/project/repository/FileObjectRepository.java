package com.weave.project.repository;

import com.weave.project.entity.FileObject;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface FileObjectRepository extends JpaRepository<FileObject, UUID> {

    /** E파트(0434943): ProjectFacade의 파일 소속 확인용 */
    long countByProjectProjectIdAndFileObjectIdIn(UUID projectId, Collection<UUID> ids);

    /** A파트: 같은 회사의 파일 조회 (A-09, A-10, A-12, A-13) */
    Optional<FileObject> findByFileObjectIdAndCompanyId(UUID fileObjectId, UUID companyId);
}
