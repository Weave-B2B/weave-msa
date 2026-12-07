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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

/** G-04: Google ID Token 검증, Weave 사용자 확인, 서비스 access token 발급. */
@Service
public class AuthService {

    private final GoogleIdTokenVerifierService googleVerifier;
    private final AuthSessionService authSessionService;
    private final AppUserRepository appUserRepository;
    private final CompanyMemberRepository companyMemberRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerificationService;

    public AuthService(
            GoogleIdTokenVerifierService googleVerifier,
            AuthSessionService authSessionService,
            AppUserRepository appUserRepository,
            CompanyMemberRepository companyMemberRepository,
            ProjectMemberRepository projectMemberRepository,
            PasswordEncoder passwordEncoder,
            EmailVerificationService emailVerificationService) {
        this.googleVerifier = googleVerifier;
        this.authSessionService = authSessionService;
        this.appUserRepository = appUserRepository;
        this.companyMemberRepository = companyMemberRepository;
        this.projectMemberRepository = projectMemberRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailVerificationService = emailVerificationService;
    }

    @Transactional
    public LoginResult loginWithGoogle(String googleIdToken) {
        VerifiedGoogleIdentity identity = googleVerifier.verify(googleIdToken);
        String authSubject = "google:" + identity.subject();

        AppUser user = appUserRepository.findUserIdByAuthSubject(authSubject).flatMap(appUserRepository::findForCredentialUpdate).orElse(null);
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
            // 탈퇴·자격 변경과 Google 로그인이 서로 과거 계정 상태를 덮어쓰지 않도록 직렬화한다.
            user = appUserRepository.findForCredentialUpdate(user.getUserId())
                    .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
            if (user.isWithdrawn()) throw new BusinessException(CommonErrorCode.AUTH_ACCOUNT_WITHDRAWN);
            if (!authSubject.equals(user.getAuthSubject())) throw new BusinessException(CommonErrorCode.GOOGLE_ID_TOKEN_INVALID);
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

        return startSession(user);
    }

    /**
     * 이메일 가입: 이메일 인증(EmailVerificationService)에서 받은 일회용 토큰이 있어야 가입된다. 가입 직후 바로 로그인한다.
     * 토큰 소비와 계정 생성은 같은 트랜잭션이라, 가입이 실패하면 토큰도 다시 쓸 수 있다.
     */
    @Transactional
    public LoginResult registerWithPassword(String name, String email, String password, String verificationToken) {
        String normalizedEmail = normalizeEmail(email);
        PasswordPolicy.validate(password);
        if (!appUserRepository.findAllByEmailIgnoreCase(normalizedEmail).isEmpty()) {
            throw new BusinessException(CommonErrorCode.AUTH_EMAIL_ALREADY_REGISTERED);
        }
        emailVerificationService.consume(verificationToken, normalizedEmail);
        AppUser user = appUserRepository.save(AppUser.newPasswordUser(name.trim(), normalizedEmail,
                passwordEncoder.encode(password)));
        linkPendingInvitations(user, normalizedEmail);
        return startSession(user);
    }

    /** 이메일/비밀번호 로그인. 이메일 존재 여부와 비밀번호 오류를 같은 응답으로 감춘다. */
    @Transactional
    public LoginResult loginWithPassword(String email, String password) {
        String normalizedEmail = normalizeEmail(email);
        AppUser user = appUserRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user == null || !user.hasPasswordCredential() || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException(CommonErrorCode.AUTH_INVALID_CREDENTIALS);
        }
        return startSession(user);
    }

    private LoginResult startSession(AppUser user) {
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

    private void linkPendingInvitations(AppUser user, String email) {
        List<CompanyMember> unlinkedInvitations = companyMemberRepository
                .findAllByUserIsNullAndMemberEmailIgnoreCase(email);
        for (CompanyMember companyMember : unlinkedInvitations) {
            companyMember.linkUser(user);
        }
        if (!unlinkedInvitations.isEmpty()) {
            companyMemberRepository.saveAll(unlinkedInvitations);
        }
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public record LoginResult(GoogleLoginResponse response, String refreshToken, long refreshTokenExpiresInSeconds) { }

    private GoogleLoginResponse.ProjectMembershipInfo toProjectInfo(ProjectMember projectMember) {
        return new GoogleLoginResponse.ProjectMembershipInfo(
                projectMember.getProjectId(), projectMember.getProjectRole());
    }
}
