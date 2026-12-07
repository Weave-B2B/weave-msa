package com.weave.common.service;

import com.weave.common.dto.GoogleLoginResponse;
import com.weave.common.dto.MyProfileResponse;
import com.weave.common.entity.AppUser;
import com.weave.common.entity.CompanyMember;
import com.weave.common.entity.ProjectMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.global.exception.BusinessException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** G-07: 로그인한 사용자와 해당 사용자의 회사·프로젝트 소속 정보를 조회한다. */
@Service
public class CurrentUserService {
    private final AppUserRepository appUserRepository;
    private final CompanyMemberRepository companyMemberRepository;
    private final ProjectMemberRepository projectMemberRepository;

    public CurrentUserService(AppUserRepository appUserRepository,
                              CompanyMemberRepository companyMemberRepository,
                              ProjectMemberRepository projectMemberRepository) {
        this.appUserRepository = appUserRepository;
        this.companyMemberRepository = companyMemberRepository;
        this.projectMemberRepository = projectMemberRepository;
    }

    @Transactional(readOnly = true)
    public MyProfileResponse getMyProfile(UUID userId) {
        AppUser user = appUserRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
        if (user.isWithdrawn()) throw new BusinessException(CommonErrorCode.AUTH_ACCOUNT_WITHDRAWN);
        List<CompanyMember> memberships = companyMemberRepository.findAllByUser_UserId(userId);
        List<UUID> membershipIds = memberships.stream().map(CompanyMember::getCompanyMemberId).toList();
        Map<UUID, List<GoogleLoginResponse.ProjectMembershipInfo>> projectsByMembership;
        if (membershipIds.isEmpty()) {
            projectsByMembership = Map.of();
        } else {
            projectsByMembership = projectMemberRepository
                    .findAllByCompanyMember_CompanyMemberIdInAndRemovedAtIsNull(membershipIds)
                    .stream()
                    .collect(Collectors.groupingBy(
                            item -> item.getCompanyMember().getCompanyMemberId(),
                            Collectors.mapping(item -> new GoogleLoginResponse.ProjectMembershipInfo(
                                    item.getProjectId(), item.getProjectRole()), Collectors.toList())));
        }

        List<GoogleLoginResponse.CompanyMembershipInfo> companies = new ArrayList<>();
        for (CompanyMember membership : memberships) {
            List<GoogleLoginResponse.ProjectMembershipInfo> projects = new ArrayList<>(
                    projectsByMembership.getOrDefault(membership.getCompanyMemberId(), List.of()));
            projects.sort(Comparator.comparing(p -> p.projectId().toString()));
            companies.add(new GoogleLoginResponse.CompanyMembershipInfo(
                    membership.getCompany().getCompanyId(), membership.getCompany().getCompanyName(),
                    membership.getCompanyMemberId(), membership.getMemberName(), membership.getMemberEmail(),
                    membership.getMemberRole(), membership.getMemberStatus(), membership.getCanApprove(),
                    List.copyOf(projects)));
        }
        companies.sort(Comparator.comparing(GoogleLoginResponse.CompanyMembershipInfo::companyName,
                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return new MyProfileResponse(
                new GoogleLoginResponse.UserInfo(user.getUserId(), user.getUserName(), user.getEmail()),
                List.copyOf(companies));
    }
}
