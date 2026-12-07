package com.weave.common.repository;

import com.weave.common.entity.CompanyMember;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CompanyMemberRepository extends JpaRepository<CompanyMember, UUID> {
    List<CompanyMember> findAllByCompany_CompanyIdAndUser_UserId(UUID companyId, UUID userId);

    @org.springframework.data.jpa.repository.Query("select distinct m.company.companyId from CompanyMember m where m.user.userId = :userId or (m.user is null and lower(m.memberEmail) = lower(:email) and upper(m.memberStatus) = 'INVITED')")
    List<UUID> findDepartureCompanyIds(@org.springframework.data.repository.query.Param("userId") UUID userId,
                                      @org.springframework.data.repository.query.Param("email") String email);

    @org.springframework.data.jpa.repository.Query("select m.company.companyId from CompanyMember m where m.companyMemberId = :id")
    Optional<UUID> findCompanyIdByMemberId(@org.springframework.data.repository.query.Param("id") UUID id);


    // 특정 사용자가 소속된 회사 구성원 정보 조회
    List<CompanyMember> findAllByUser_UserId(UUID userId);

    List<CompanyMember> findAllByUserIsNullAndMemberEmailIgnoreCase(String memberEmail);

    List<CompanyMember> findAllByCompany_CompanyId(UUID companyId);

    /** 온보딩: 이메일로 온 초대 (상태로 거른다) */
    List<CompanyMember> findAllByMemberEmailIgnoreCaseAndMemberStatusIgnoreCase(String memberEmail, String memberStatus);

    List<CompanyMember> findAllByCompany_CompanyIdAndMemberRoleIgnoreCase(UUID companyId, String memberRole);

    List<CompanyMember> findAllByCompany_CompanyIdAndMemberEmailIgnoreCase(UUID companyId, String memberEmail);

    Optional<CompanyMember> findByCompanyMemberIdAndCompany_CompanyId(UUID companyMemberId, UUID companyId);

    /** Serializes concurrent activation attempts for the same company member. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CompanyMember> findByCompanyMemberId(UUID companyMemberId);

    List<CompanyMember> findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(
            UUID companyId, UUID userId, String memberStatus);
}
