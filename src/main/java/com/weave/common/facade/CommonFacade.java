package com.weave.common.facade;

import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * G파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 common의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.common.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
public class CommonFacade {

    private final CompanyMemberRepository companyMemberRepository;
    private final ProjectMemberRepository projectMemberRepository;

    public void assertProjectAccess(UUID companyMemberId, UUID projectId) {
        var member = companyMemberRepository.findById(companyMemberId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.UNAUTHORIZED));
        if (!"ACTIVE".equals(member.getMemberStatus())
                || !projectMemberRepository.existsByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(
                        projectId, companyMemberId)) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        }
    }

    public void assertCanApprove(UUID companyMemberId, UUID projectId) {
        assertProjectAccess(companyMemberId, projectId);
        var member = companyMemberRepository.findById(companyMemberId).orElseThrow();
        if (!Boolean.TRUE.equals(member.getCanApprove())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "승인 권한이 없습니다.");
        }
    }
}
