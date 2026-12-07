package com.weave.common.service;

import com.weave.common.dto.GoogleLoginResponse;
import com.weave.common.dto.InvitationResponse;
import com.weave.common.dto.WorkspaceCreateRequest;
import com.weave.common.entity.AppUser;
import com.weave.common.entity.Company;
import com.weave.common.entity.CompanyMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.CompanyRepository;
import com.weave.global.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 온보딩 (Google 로그인 직후, 소속 회사가 없을 때).
 * <ul>
 *   <li>새 워크스페이스 생성: 회사를 만들고 만든 사람을 OWNER(ACTIVE, 승인 권한)로 등록한다</li>
 *   <li>초대받고 시작: 내 이메일로 온 INVITED 초대를 보고, 수락하면 계정을 연결하고 ACTIVE로 바꾼다</li>
 * </ul>
 * 로그인(AuthService)은 같은 이메일의 초대에 계정을 연결만 하고 상태는 바꾸지 않으므로, 초대받은 사람은 수락해야 API를 쓸 수 있다.
 */
@Service
public class OnboardingService {

    private static final String INVITED = "INVITED";

    private final AppUserRepository appUserRepository;
    private final CompanyRepository companyRepository;
    private final CompanyMemberRepository companyMemberRepository;
    private final AuditEventService auditEventService;

    public OnboardingService(AppUserRepository appUserRepository, CompanyRepository companyRepository,
                             CompanyMemberRepository companyMemberRepository, AuditEventService auditEventService) {
        this.appUserRepository = appUserRepository;
        this.companyRepository = companyRepository;
        this.companyMemberRepository = companyMemberRepository;
        this.auditEventService = auditEventService;
    }

    /** 새 워크스페이스 생성 — 만든 사람이 OWNER */
    @Transactional
    public GoogleLoginResponse.CompanyMembershipInfo createWorkspace(UUID userId, WorkspaceCreateRequest request) {
        AppUser user = requireUserForWrite(userId);
        if (!StringUtils.hasText(user.getEmail())) {
            throw new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND, "이메일이 없는 계정은 워크스페이스를 만들 수 없습니다.");
        }
        Company company = companyRepository.save(Company.create(request.companyName().trim(),
                StringUtils.hasText(request.usagePurpose()) ? request.usagePurpose().trim() : null));
        String email = user.getEmail().trim().toLowerCase(Locale.ROOT);
        CompanyMember owner = companyMemberRepository.save(
                CompanyMember.newOwner(company, user, displayName(user), email));
        auditEventService.record(userId, owner.getCompanyMemberId(), company.getCompanyId(), null,
                "COMPANY_CREATED", "COMPANY", company.getCompanyId(),
                Map.of("companyName", company.getCompanyName(),
                        "usagePurpose", company.getUsagePurpose() == null ? "" : company.getUsagePurpose()));
        return toMembership(owner);
    }

    /** 내 이메일로 온 초대 목록 (아직 수락하지 않은 것) */
    @Transactional(readOnly = true)
    public List<InvitationResponse> listMyInvitations(UUID userId) {
        AppUser user = requireUser(userId);
        if (!StringUtils.hasText(user.getEmail())) {
            return List.of();
        }
        return companyMemberRepository.findAllByMemberEmailIgnoreCaseAndMemberStatusIgnoreCase(user.getEmail().trim(), INVITED)
                .stream()
                .filter(member -> member.getUser() == null || member.getUser().getUserId().equals(userId))
                .sorted(Comparator.comparing(CompanyMember::getCreatedAt).reversed())
                .map(member -> new InvitationResponse(member.getCompanyMemberId(), member.getCompany().getCompanyId(),
                        member.getCompany().getCompanyName(), member.getMemberName(), member.getMemberEmail(),
                        member.getMemberRole(), member.getCanApprove(), member.getCreatedAt()))
                .toList();
    }

    /** 초대 수락 — 내 이메일로 온 INVITED 초대만 */
    @Transactional
    public GoogleLoginResponse.CompanyMembershipInfo acceptInvitation(UUID userId, UUID companyMemberId) {
        AppUser user = requireUserForWrite(userId);
        UUID companyId = companyMemberRepository.findCompanyIdByMemberId(companyMemberId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.INVITATION_NOT_FOUND));
        companyRepository.findForMembershipChange(companyId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.COMPANY_NOT_FOUND));
        CompanyMember member = companyMemberRepository.findByCompanyMemberId(companyMemberId)
                .filter(CompanyMember::isInvited)
                .filter(m -> StringUtils.hasText(user.getEmail()) && m.getMemberEmail().equalsIgnoreCase(user.getEmail().trim()))
                .filter(m -> m.getUser() == null || m.getUser().getUserId().equals(userId))
                .orElseThrow(() -> new BusinessException(CommonErrorCode.INVITATION_NOT_FOUND));
        member.acceptInvitation(user);
        auditEventService.record(userId, member.getCompanyMemberId(), member.getCompany().getCompanyId(), null,
                "COMPANY_MEMBER_JOINED", "COMPANY_MEMBER", member.getCompanyMemberId(),
                Map.of("memberEmail", member.getMemberEmail(), "memberRole", member.getMemberRole()));
        return toMembership(member);
    }

    private AppUser requireUserForWrite(UUID userId) {
        AppUser user = appUserRepository.findForCredentialUpdate(userId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
        if (user.isWithdrawn()) throw new BusinessException(CommonErrorCode.AUTH_ACCOUNT_WITHDRAWN);
        return user;
    }

    private AppUser requireUser(UUID userId) {
        return appUserRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
    }

    private static String displayName(AppUser user) {
        if (StringUtils.hasText(user.getUserName())) {
            return user.getUserName().trim();
        }
        return user.getEmail().split("@", 2)[0];
    }

    private static GoogleLoginResponse.CompanyMembershipInfo toMembership(CompanyMember member) {
        return new GoogleLoginResponse.CompanyMembershipInfo(member.getCompany().getCompanyId(),
                member.getCompany().getCompanyName(), member.getCompanyMemberId(), member.getMemberName(),
                member.getMemberEmail(), member.getMemberRole(), member.getMemberStatus(), member.getCanApprove(),
                List.of());
    }
}
