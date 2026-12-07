package com.weave.common.service;

import com.weave.common.dto.CompanyMemberCreateRequest;
import com.weave.common.dto.CompanyMemberResponse;
import com.weave.common.dto.CompanyMemberUpdateRequest;
import com.weave.common.entity.Company;
import com.weave.common.entity.CompanyMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.CompanyRepository;
import com.weave.global.exception.BusinessException;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class CompanyMemberService {
    private static final List<String> EDITABLE_STATUSES = List.of("INVITED", "ACTIVE", "INACTIVE", "SUSPENDED");
    private final CompanyRepository companyRepository;
    private final CompanyMemberRepository memberRepository;
    private final AuditEventService auditEventService;
    private final AuthMailService mailService;
    private final String invitationLink;

    public CompanyMemberService(CompanyRepository companyRepository, CompanyMemberRepository memberRepository,
                                AuditEventService auditEventService, AuthMailService mailService,
                                @Value("${app.web.base-url:http://localhost:5173}") String webBaseUrl) {
        this.companyRepository = companyRepository;
        this.memberRepository = memberRepository;
        this.auditEventService = auditEventService;
        this.mailService = mailService;
        this.invitationLink = webBaseUrl.replaceAll("/+$", "") + "/?invitation=1#/onboarding-invitation";
    }

    @Transactional(readOnly = true)
    public List<CompanyMemberResponse> list(UUID companyId, UUID currentUserId, String roleFilter) {
        requireCompany(companyId);
        CompanyMember caller = requireActiveMembership(companyId, currentUserId);
        if (!RolePermissionService.canReadCompanyMembers(caller.getMemberRole())) {
            throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_READ_FORBIDDEN);
        }
        List<CompanyMember> members = StringUtils.hasText(roleFilter)
                ? memberRepository.findAllByCompany_CompanyIdAndMemberRoleIgnoreCase(companyId, roleFilter.trim())
                : memberRepository.findAllByCompany_CompanyId(companyId);
        return members.stream()
                .sorted(Comparator.comparing(CompanyMember::getMemberEmail, String.CASE_INSENSITIVE_ORDER))
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public CompanyMemberResponse invite(UUID companyId, UUID currentUserId, CompanyMemberCreateRequest request) {
        Company company = requireCompany(companyId);
        CompanyMember caller = requireManagerMembership(companyId, currentUserId);
        String email = request.memberEmail().trim().toLowerCase(Locale.ROOT);
        if (memberRepository.findAllByCompany_CompanyIdAndMemberEmailIgnoreCase(companyId, email).stream()
                .anyMatch(existing -> !existing.hasLeft())) {
            throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_EMAIL_ALREADY_EXISTS);
        }
        String normalizedRole = request.memberRole().trim().toUpperCase(Locale.ROOT);
        if (!RolePermissionService.isKnownRole(normalizedRole)) {
            throw new BusinessException(CommonErrorCode.ROLE_PERMISSION_UNKNOWN,
                    "등록 가능한 역할: OWNER, ADMIN, COMPANY_ADMIN, PM, APPROVER, MEMBER");
        }
        if (isElevatedRole(normalizedRole) && !"OWNER".equalsIgnoreCase(caller.getMemberRole())) {
            throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_ROLE_ASSIGNMENT_FORBIDDEN,
                    "OWNER 역할만 OWNER/ADMIN/COMPANY_ADMIN 역할을 부여할 수 있습니다.");
        }
        CompanyMember member = CompanyMember.newInvitation(company, request.memberName().trim(), email,
                normalizedRole, Boolean.TRUE.equals(request.canApprove()), caller.getCompanyMemberId());
        CompanyMember saved = memberRepository.save(member);
        auditEventService.record(currentUserId, caller.getCompanyMemberId(), companyId, null,
                "COMPANY_MEMBER_INVITED", "COMPANY_MEMBER", saved.getCompanyMemberId(),
                Map.of("memberEmail", email, "memberRole", saved.getMemberRole(),
                        "memberStatus", saved.getMemberStatus(), "canApprove", Boolean.TRUE.equals(saved.getCanApprove())));
        // 제약 조건·감사 기록 SQL을 먼저 확인한다. 메일 발송 오류는 런타임 예외로 전파해 초대도 롤백한다.
        memberRepository.flush();
        mailService.sendWorkspaceInvitation(email, company.getCompanyName(), saved.getMemberRole(), invitationLink);
        return toResponse(saved);
    }

    @Transactional
    public CompanyMemberResponse update(UUID companyId, UUID companyMemberId, UUID currentUserId,
                                        CompanyMemberUpdateRequest request) {
        companyRepository.findForMembershipChange(companyId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.COMPANY_NOT_FOUND));
        CompanyMember caller = requireManagerMembership(companyId, currentUserId);
        CompanyMember member = memberRepository.findByCompanyMemberIdAndCompany_CompanyId(companyMemberId, companyId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.MEMBER_NOT_FOUND));
        if (request.memberRole() == null && request.canApprove() == null && request.memberStatus() == null) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT,
                    "memberRole, canApprove, memberStatus 중 하나 이상을 지정해야 합니다.");
        }
        String requestedRole = request.memberRole();
        if (requestedRole != null) {
            requestedRole = requestedRole.trim().toUpperCase(Locale.ROOT);
            if (!RolePermissionService.isKnownRole(requestedRole)) {
                throw new BusinessException(CommonErrorCode.ROLE_PERMISSION_UNKNOWN,
                        "등록 가능한 역할: OWNER, ADMIN, COMPANY_ADMIN, PM, APPROVER, MEMBER");
            }
        }
        String status = request.memberStatus();
        if (requestedRole != null && isElevatedRole(requestedRole)
                && !"OWNER".equalsIgnoreCase(caller.getMemberRole())) {
            throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_ROLE_ASSIGNMENT_FORBIDDEN,
                    "OWNER 역할만 OWNER/ADMIN/COMPANY_ADMIN 역할을 부여할 수 있습니다.");
        }
        if (status != null) {
            status = status.trim().toUpperCase(Locale.ROOT);
            if (!EDITABLE_STATUSES.contains(status)) {
                throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_STATUS_INVALID,
                        "허용 상태: " + String.join(", ", EDITABLE_STATUSES));
            }
        }
        if (member.hasLeft() || member.getUser() != null && member.getUser().isWithdrawn())
            throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_LEFT);
        if ("OWNER".equalsIgnoreCase(member.getMemberRole()) && !"OWNER".equalsIgnoreCase(caller.getMemberRole()))
            throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_ROLE_ASSIGNMENT_FORBIDDEN);
        if (requestedRole != null && !"OWNER".equals(requestedRole) || status != null && !"ACTIVE".equals(status))
            CompanyOwnershipPolicy.requireAnotherOwner(member, memberRepository.findAllByCompany_CompanyId(companyId));
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("memberRole", member.getMemberRole());
        before.put("canApprove", member.getCanApprove());
        before.put("memberStatus", member.getMemberStatus());
        member.updateMembership(requestedRole, request.canApprove(), status);
        CompanyMember saved = memberRepository.save(member);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("before", before);
        details.put("after", Map.of("memberRole", saved.getMemberRole(),
                "canApprove", Boolean.TRUE.equals(saved.getCanApprove()), "memberStatus", saved.getMemberStatus()));
        auditEventService.record(currentUserId, caller.getCompanyMemberId(),
                companyId, null, "COMPANY_MEMBER_UPDATED", "COMPANY_MEMBER", saved.getCompanyMemberId(), details);
        return toResponse(saved);
    }

    private boolean isElevatedRole(String role) {
        return "OWNER".equalsIgnoreCase(role) || "ADMIN".equalsIgnoreCase(role)
                || "COMPANY_ADMIN".equalsIgnoreCase(role);
    }

    private Company requireCompany(UUID companyId) {
        return companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.COMPANY_NOT_FOUND));
    }

    private CompanyMember requireActiveMembership(UUID companyId, UUID userId) {
        return memberRepository.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(
                        companyId, userId, "ACTIVE").stream().findFirst()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.COMPANY_ACCESS_DENIED));
    }

    private CompanyMember requireManagerMembership(UUID companyId, UUID userId) {
        CompanyMember caller = requireActiveMembership(companyId, userId);
        if (!RolePermissionService.canManageCompanyMembers(caller.getMemberRole())) {
            throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_MANAGEMENT_FORBIDDEN);
        }
        return caller;
    }

    private CompanyMemberResponse toResponse(CompanyMember member) {
        UUID userId = member.getUser() == null ? null : member.getUser().getUserId();
        // 계정이 연결된 구성원은 계정 이름(Google 이름)을 보여준다. 초대 때 넣은 이름(이메일 앞부분 등)보다 우선
        String accountName = member.getUser() == null ? null : member.getUser().getUserName();
        String memberName = StringUtils.hasText(accountName) ? accountName.trim() : member.getMemberName();
        return new CompanyMemberResponse(member.getCompanyMemberId(), member.getCompany().getCompanyId(),
                member.getCompany().getCompanyName(), userId, memberName, member.getMemberEmail(),
                member.getMemberRole(), member.getMemberStatus(), member.getCanApprove(), member.getCreatedAt());
    }
}
