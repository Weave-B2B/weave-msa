package com.weave.project.repository;

import com.weave.project.entity.DocumentChunk;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.weave.project.entity.DocumentVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentChunkRepository extends JpaRepository<DocumentChunk, UUID> {

    /** ProjectFacade.getChunks: 청크와 문서 버전·문서를 한 번에 조회 */
    @Query("select c from DocumentChunk c join fetch c.documentVersion v join fetch v.document "
            + "where c.documentChunkId in :ids")
    List<DocumentChunk> findWithDocumentByIds(@Param("ids") Collection<UUID> ids);

    /** ProjectFacade.findChunk: 조항 + 페이지. 여러 개면 시작 위치가 가장 앞선 청크 */
    Optional<DocumentChunk> findFirstByDocumentVersionDocumentVersionIdAndParagraphRefAndPageNumberOrderByStartOffsetAscDocumentChunkIdAsc(
            UUID documentVersionId, String paragraphRef, Integer pageNumber);

    /** ProjectFacade.findChunk: 조항만 (페이지를 모를 때) */
    Optional<DocumentChunk> findFirstByDocumentVersionDocumentVersionIdAndParagraphRefOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
            UUID documentVersionId, String paragraphRef);

    /** ProjectFacade.findChunk: 페이지만 (조항을 모를 때) */
    Optional<DocumentChunk> findFirstByDocumentVersionDocumentVersionIdAndPageNumberOrderByStartOffsetAscDocumentChunkIdAsc(
            UUID documentVersionId, Integer pageNumber);

    /** A-22 문서 버전의 청크 (정렬은 Pageable로) */
    Page<DocumentChunk> findByDocumentVersion(DocumentVersion documentVersion, Pageable pageable);

    /** A-22 문서 버전의 특정 페이지 청크 */
    Page<DocumentChunk> findByDocumentVersionAndPageNumber(DocumentVersion documentVersion, Integer pageNumber,
                                                            Pageable pageable);

    /** Agent2 내부 조회: 기준선 문서 버전들의 AI 색인 청크 */
    List<DocumentChunk> findByDocumentVersionInAndChunkOriginOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
            Collection<DocumentVersion> versions, String chunkOrigin);

    /** 문서 완전 삭제: 버전들의 청크를 지운다 */
    @org.springframework.data.jpa.repository.Modifying
    @Query("delete from DocumentChunk c where c.documentVersion in :versions")
    int deleteByVersions(@Param("versions") Collection<DocumentVersion> versions);

    List<DocumentChunk> findByDocumentVersionInOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
            Collection<DocumentVersion> versions);
}
