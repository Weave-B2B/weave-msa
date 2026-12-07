package com.weave.common.service;

import com.weave.common.entity.CompanyMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.Collection;
import java.util.Objects;

/** 호출자는 회사 행 잠금을 잡은 뒤 최신 구성원으로 검사한다. */
final class CompanyOwnershipPolicy {
    private CompanyOwnershipPolicy() { }
    static boolean isActiveOwner(CompanyMember member) {
        return "ACTIVE".equalsIgnoreCase(member.getMemberStatus()) && "OWNER".equalsIgnoreCase(member.getMemberRole());
    }
    static boolean isLastOwner(CompanyMember member, Collection<CompanyMember> all) {
        return isActiveOwner(member) && all.stream().noneMatch(other -> !Objects.equals(other.getCompanyMemberId(), member.getCompanyMemberId()) && isActiveOwner(other));
    }
    static void requireAnotherOwner(CompanyMember member, Collection<CompanyMember> all) {
        if (isLastOwner(member, all)) throw new BusinessException(CommonErrorCode.COMPANY_LAST_OWNER);
    }
}
