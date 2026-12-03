package com.weave.agreement.repository;

import com.weave.agreement.entity.ChangeAgreement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;

public interface ChangeAgreementRepository extends JpaRepository<ChangeAgreement, UUID> {
    List<ChangeAgreement> findByProjectIdOrderByFinalizedAtAsc(UUID projectId);
    boolean existsByCustomerResponseCustomerResponseId(UUID customerResponseId);
    Optional<ChangeAgreement> findByCustomerResponseCustomerResponseId(UUID customerResponseId);

    /** 기준선 삭제 판단용: 이 기준선들 중 합의 근거로 쓰인 것 */
    @org.springframework.data.jpa.repository.Query("select distinct a.baselineId from ChangeAgreement a where a.baselineId in :ids")
    java.util.List<UUID> findUsedBaselineIds(@org.springframework.data.repository.query.Param("ids") java.util.Collection<UUID> ids);
}
