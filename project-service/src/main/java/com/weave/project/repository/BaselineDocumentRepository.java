package com.weave.project.repository;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.DocumentVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface BaselineDocumentRepository extends JpaRepository<BaselineDocument, UUID> {

    /** 기준선에 들어간 문서 버전 (버전·문서 함께 조회) */
    @Query("select bd from BaselineDocument bd join fetch bd.documentVersion v join fetch v.document "
            + "where bd.baseline = :baseline")
    List<BaselineDocument> findWithVersionByBaseline(@Param("baseline") Baseline baseline);

    boolean existsByDocumentVersion(DocumentVersion documentVersion);

    /** 이 버전들 중 하나라도 어느 기준선(과거 포함)에 들어간 적이 있는지 */
    boolean existsByDocumentVersionIn(Collection<DocumentVersion> documentVersions);

    /** [documentVersionId(UUID), baselineVersionNo(Integer)] — 버전이 들어간 기준선 번호 */
    @Query("select bd.documentVersion.documentVersionId, b.baselineVersionNo from BaselineDocument bd "
            + "join bd.baseline b where bd.documentVersion in :versions order by b.baselineVersionNo")
    List<Object[]> findBaselineVersionNos(@Param("versions") Collection<DocumentVersion> versions);

    /** [baselineId(UUID), 문서 수(Long)] */
    @Query("select bd.baseline.baselineId, count(bd) from BaselineDocument bd "
            + "where bd.baseline in :baselines group by bd.baseline.baselineId")
    List<Object[]> countByBaselines(@Param("baselines") Collection<Baseline> baselines);

    /** ProjectFacade.getChunks: 문서 버전 ID → 그 버전이 들어간 기준선 ID (행마다 [documentVersionId, baselineId]) */
    @Query("select bd.documentVersion.documentVersionId, bd.baseline.baselineId from BaselineDocument bd "
            + "where bd.documentVersion.documentVersionId in :versionIds")
    List<Object[]> findBaselineIdsByVersionIds(@Param("versionIds") Collection<UUID> versionIds);
}
