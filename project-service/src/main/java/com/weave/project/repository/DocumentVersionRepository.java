package com.weave.project.repository;

import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.Project;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentVersionRepository extends JpaRepository<DocumentVersion, UUID> {

    @Query("select coalesce(max(v.documentVersionNo), 0) from DocumentVersion v where v.document = :document")
    int findMaxVersionNo(@Param("document") Document document);

    Optional<DocumentVersion> findByDocumentVersionIdAndDocument(UUID documentVersionId, Document document);

    Page<DocumentVersion> findByDocument(Document document, Pageable pageable);

    List<DocumentVersion> findAllByDocument(Document document);

    /** 파일로 문서 버전 찾기 — 내려받기 이름을 문서명·버전으로 정리할 때 쓴다 */
    List<DocumentVersion> findByFileObject(com.weave.project.entity.FileObject fileObject);

    /** 같은 프로젝트에 내용이 같은 파일(sha256)이 이미 올라가 있는지 — 휴지통 문서 포함 */
    @Query("select v from DocumentVersion v join fetch v.document d join v.fileObject f "
            + "where d.project = :project and f.sha256 = :sha256 order by v.createdAt desc")
    List<DocumentVersion> findSameFileInProject(@Param("project") Project project, @Param("sha256") String sha256);

    /** 같은 프로젝트의 삭제되지 않은 문서 버전 중 지정한 sha256 목록과 일치하는 버전 조회 */
    @Query("select v from DocumentVersion v join fetch v.document d join fetch v.fileObject f "
            + "where d.project = :project and d.deletedAt is null and f.sha256 in :sha256s "
            + "order by v.createdAt desc, v.documentVersionNo desc")
    List<DocumentVersion> findActiveByProjectAndSha256In(@Param("project") Project project,
                                                        @Param("sha256s") Collection<String> sha256s);

    long countByFileObject(com.weave.project.entity.FileObject fileObject);

    List<DocumentVersion> findAllByExtractionStatus(com.weave.project.entity.enums.ProcessingStatus extractionStatus);

    /** 프로젝트 안의 문서 버전만 (문서 함께 조회) */
    @Query("select v from DocumentVersion v join fetch v.document d "
            + "where v.documentVersionId in :ids and d.project = :project")
    List<DocumentVersion> findAllInProject(@Param("ids") Collection<UUID> ids, @Param("project") Project project);

    /** 문서별 최신 버전 */
    @Query("select v from DocumentVersion v where v.document in :documents and v.documentVersionNo = "
            + "(select max(v2.documentVersionNo) from DocumentVersion v2 where v2.document = v.document)")
    List<DocumentVersion> findLatestByDocuments(@Param("documents") Collection<Document> documents);

    /** [documentId(UUID), 최신 버전 번호(Integer)] — 프로젝트의 모든 문서 */
    @Query("select v.document.documentId, max(v.documentVersionNo) from DocumentVersion v "
            + "where v.document.project = :project group by v.document.documentId")
    List<Object[]> findLatestVersionNos(@Param("project") Project project);

    /** 기준선과 독립된, 적용일이 지난 승인 영향 산정 자료만 조회한다. */
    @Query("select v from DocumentVersion v join fetch v.document d join fetch v.fileObject f "
            + "where d.project.projectId = :projectId and d.documentType = :type and d.deletedAt is null "
            + "and v.documentApprovalStatus = :approval and v.extractionStatus = :status "
            + "and (v.documentEffectiveDate is null or v.documentEffectiveDate <= :asOf) "
            + "order by v.createdAt desc, v.documentVersionNo desc, v.documentVersionId desc")
    List<DocumentVersion> findImpactWorkbooks(@Param("projectId") UUID projectId,
            @Param("type") com.weave.project.entity.enums.DocumentType type,
            @Param("approval") com.weave.project.entity.enums.DocumentApprovalStatus approval,
            @Param("status") com.weave.project.entity.enums.ProcessingStatus status,
            @Param("asOf") java.time.LocalDate asOf, Pageable pageable);

    /** ProjectFacade: 문서 버전이 그 프로젝트 소속인지 확인 */
    boolean existsByDocumentVersionIdAndDocumentProjectProjectId(UUID documentVersionId, UUID projectId);
}
