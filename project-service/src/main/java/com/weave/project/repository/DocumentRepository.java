package com.weave.project.repository;

import com.weave.project.entity.Document;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.DocumentType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentRepository extends JpaRepository<Document, UUID> {

    Optional<Document> findByDocumentIdAndProject(UUID documentId, Project project);

    /** 삭제되지 않은 문서 */
    Optional<Document> findByDocumentIdAndProjectAndDeletedAtIsNull(UUID documentId, Project project);

    List<Document> findByProject(Project project);

    List<Document> findByProjectAndDeletedAtIsNull(Project project);

    /** 휴지통: 삭제한 문서 (최근 삭제 순) */
    List<Document> findByProjectAndDeletedAtIsNotNullOrderByDeletedAtDesc(Project project);

    Optional<Document> findByDocumentIdAndProjectAndDeletedAtIsNotNull(UUID documentId, Project project);

    Page<Document> findByProject(Project project, Pageable pageable);

    Page<Document> findByProjectAndDocumentType(Project project, DocumentType documentType, Pageable pageable);

    /** A-11: 유형(여러 개)·검색어(제목·문서 코드, 소문자 like 패턴. 검색어가 없으면 "%") */
    @Query("select d from Document d where d.project = :project and d.deletedAt is null and d.documentType in :types "
            + "and (lower(d.documentTitle) like :keyword escape '\\' or lower(d.documentCode) like :keyword escape '\\')")
    Page<Document> search(@Param("project") Project project, @Param("types") Collection<DocumentType> types,
                          @Param("keyword") String keyword, Pageable pageable);

    /** 같은 이름 확인 (대소문자·앞뒤 공백 무시) */
    @Query("select d from Document d where d.project = :project and d.deletedAt is null and lower(trim(d.documentTitle)) = lower(trim(:title)) "
            + "order by d.createdAt asc")
    List<Document> findSameTitle(@Param("project") Project project, @Param("title") String title);

    /** 문서 코드 발급: 같은 앞자리로 시작하는 코드 (삭제된 문서 코드도 다시 쓰지 않는다) */
    @Query("select d.documentCode from Document d where d.project = :project and d.documentCode like :prefix")
    List<String> findCodesStartingWith(@Param("project") Project project, @Param("prefix") String prefix);
}
