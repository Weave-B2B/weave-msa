package com.weave.common.service;

import com.weave.common.dto.GoogleLoginResponse;
import com.weave.common.entity.AppUser;
import com.weave.common.entity.CompanyMember;
import com.weave.common.entity.ProjectMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.common.security.GoogleIdTokenVerifierService;
import com.weave.common.security.VerifiedGoogleIdentity;
import com.weave.global.exception.BusinessException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** G-04: Google ID Token 검증, Weave 사용자 확인, 서비스 access token 발급. */
@Service
public class AuthService {

    private final GoogleIdTokenVerifierService googleVerifier;
    private final AuthSessionService authSessionService;
    private final AppUserRepository appUserRepository;
    private final CompanyMemberRepository companyMemberRepository;
    private final ProjectMemberRepository projectMemberRepository;

    public AuthService(
            GoogleIdTokenVerifierService googleVerifier,
            AuthSessionService authSessionService,
            AppUserRepository appUserRepository,
            CompanyMemberRepository companyMemberRepository,
            ProjectMemberRepository projectMemberRepository) {
        this.googleVerifier = googleVerifier;
        this.authSessionService = authSessionService;
        this.appUserRepository = appUserRepository;
        this.companyMemberRepository = companyMemberRepository;
        this.projectMemberRepository = projectMemberRepository;
    }

    @Transactional
    public LoginResult loginWithGoogle(String googleIdToken) {
        VerifiedGoogleIdentity identity = googleVerifier.verify(googleIdToken);
        String authSubject = "google:" + identity.subject();

        AppUser user = appUserRepository.findByAuthSubject(authSubject).orElse(null);
        if (user == null) {
            // 이메일만 같다는 이유로 기존 계정을 자동 병합하지 않는다.
            // 서로 다른 Google identity의 잘못된 계정 연결을 방지한다.
            List<AppUser> emailMatches = appUserRepository.findAllByEmailIgnoreCase(identity.email());
            if (!emailMatches.isEmpty()) {
                throw new BusinessException(CommonErrorCode.AUTH_ACCOUNT_LINK_REQUIRED);
            }
            String displayName = identity.name();
            if (displayName == null || displayName.isBlank()) {
                displayName = identity.email().split("@", 2)[0];
            }
            user = appUserRepository.save(AppUser.newGoogleUser(authSubject, displayName, identity.email()));
        } else {
            user.updateGoogleProfile(identity.name(), identity.email());
            user = appUserRepository.save(user);
        }

        // 이메일로 초대되었지만 아직 user_id가 연결되지 않은 회사 구성원만 연결한다.
        // 멤버 권한/상태는 변경하지 않는다. 권한 부여는 기존 company_member/project_member 데이터에 따른다.
        List<CompanyMember> unlinkedInvitations = companyMemberRepository
                .findAllByUserIsNullAndMemberEmailIgnoreCase(identity.email());
        for (CompanyMember companyMember : unlinkedInvitations) {
            companyMember.linkUser(user);
        }
        if (!unlinkedInvitations.isEmpty()) {
            companyMemberRepository.saveAll(unlinkedInvitations);
        }

        List<CompanyMember> memberships = companyMemberRepository.findAllByUser_UserId(user.getUserId());
        List<UUID> membershipIds = memberships.stream()
                .map(CompanyMember::getCompanyMemberId)
                .toList();

        Map<UUID, List<GoogleLoginResponse.ProjectMembershipInfo>> projectsByMembership;
        if (membershipIds.isEmpty()) {
            projectsByMembership = Map.of();
        } else {
            projectsByMembership = projectMemberRepository
                    .findAllByCompanyMember_CompanyMemberIdInAndRemovedAtIsNull(membershipIds)
                    .stream()
                    .collect(Collectors.groupingBy(
                            projectMember -> projectMember.getCompanyMember().getCompanyMemberId(),
                            Collectors.mapping(this::toProjectInfo, Collectors.toList())));
        }

        List<GoogleLoginResponse.CompanyMembershipInfo> companyInfos = new ArrayList<>();
        for (CompanyMember membership : memberships) {
            List<GoogleLoginResponse.ProjectMembershipInfo> projects = new ArrayList<>(
                    projectsByMembership.getOrDefault(membership.getCompanyMemberId(), List.of()));
            projects.sort(Comparator.comparing(
                    project -> project.projectId() == null ? "" : project.projectId().toString()));
            companyInfos.add(new GoogleLoginResponse.CompanyMembershipInfo(
                    membership.getCompany().getCompanyId(),
                    membership.getCompany().getCompanyName(),
                    membership.getCompanyMemberId(),
                    membership.getMemberName(),
                    membership.getMemberEmail(),
                    membership.getMemberRole(),
                    membership.getMemberStatus(),
                    membership.getCanApprove(),
                    List.copyOf(projects)));
        }
        companyInfos.sort(Comparator.comparing(GoogleLoginResponse.CompanyMembershipInfo::companyName,
                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));

        AuthSessionService.TokenBundle tokens = authSessionService.startSession(user.getUserId(), user.getEmail());
        GoogleLoginResponse response = new GoogleLoginResponse(
                tokens.accessToken(),
                "Bearer",
                tokens.accessTokenExpiresInSeconds(),
                new GoogleLoginResponse.UserInfo(user.getUserId(), user.getUserName(), user.getEmail()),
                List.copyOf(companyInfos));
        return new LoginResult(response, tokens.refreshToken(), tokens.refreshTokenExpiresInSeconds());
    }

    public record LoginResult(GoogleLoginResponse response, String refreshToken, long refreshTokenExpiresInSeconds) { }

    private GoogleLoginResponse.ProjectMembershipInfo toProjectInfo(ProjectMember projectMember) {
        return new GoogleLoginResponse.ProjectMembershipInfo(
                projectMember.getProjectId(), projectMember.getProjectRole());
    }
}
