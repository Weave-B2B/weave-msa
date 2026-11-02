package com.weave.common.service;

import com.weave.common.dto.ProjectMemberCreateRequest;
import com.weave.common.dto.ProjectMemberResponse;
import com.weave.common.entity.CompanyMember;
import com.weave.common.entity.ProjectMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.global.exception.BusinessException;
import com.weave.project.dto.ProjectMembershipContext;
import com.weave.project.facade.ProjectFacade;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** G-08~G-10: 프로젝트 구성원 조회·추가·제거. 제거는 ERD의 removed_at을 사용하는 soft delete다. */
@Service
public class ProjectMembershipService {
    private final ProjectFacade projectFacade;
    private final CompanyMemberRepository companyMemberRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final AuditEventService auditEventService;

    public ProjectMembershipService(ProjectFacade projectFacade,
                                    CompanyMemberRepository companyMemberRepository,
                                    ProjectMemberRepository projectMemberRepository,
                                    AuditEventService auditEventService) {
        this.projectFacade = projectFacade;
        this.companyMemberRepository = companyMemberRepository;
        this.projectMemberRepository = projectMemberRepository;
        this.auditEventService = auditEventService;
    }

    @Transactional(readOnly = true)
    public List<ProjectMemberResponse> list(UUID projectId, UUID currentUserId, String roleFilter) {
        ProjectMembershipContext project = requireProject(projectId);
        CompanyMember caller = requireActiveCompanyMembership(project.companyId(), currentUserId);
        authorizeProjectRead(projectId, caller);

        List<ProjectMember> members = StringUtils.hasText(roleFilter)
                ? projectMemberRepository.findAllByProjectIdAndProjectRoleIgnoreCaseAndRemovedAtIsNull(
                        projectId, roleFilter.trim())
                : projectMemberRepository.findAllByProjectIdAndRemovedAtIsNull(projectId);
        return members.stream()
                .filter(member -> "ACTIVE".equalsIgnoreCase(member.getCompanyMember().getMemberStatus()))
                .sorted(Comparator.comparing(m -> m.getCompanyMember().getMemberEmail(),
                        String.CASE_INSENSITIVE_ORDER))
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public ProjectMemberResponse add(UUID projectId, UUID currentUserId, ProjectMemberCreateRequest request) {
        ProjectMembershipContext project = requireProject(projectId);
        CompanyMember caller = requireActiveCompanyMembership(project.companyId(), currentUserId);
        authorizeProjectManagement(projectId, caller);

        CompanyMember target = companyMemberRepository.findByCompanyMemberId(request.companyMemberId())
                .orElseThrow(() -> new BusinessException(CommonErrorCode.MEMBER_NOT_FOUND));
        if (!target.getCompany().getCompanyId().equals(project.companyId())) {
            throw new BusinessException(CommonErrorCode.PROJECT_MEMBER_COMPANY_MISMATCH);
        }
        if (!"ACTIVE".equalsIgnoreCase(target.getMemberStatus())) {
            throw new BusinessException(CommonErrorCode.PROJECT_MEMBER_TARGET_NOT_ACTIVE);
        }
        String role = normalizeProjectRole(request.projectRole());

        var activeMembership = projectMemberRepository.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(
                projectId, target.getCompanyMemberId());
        if (activeMembership.isPresent()) {
            throw new BusinessException(CommonErrorCode.PROJECT_MEMBER_ALREADY_EXISTS);
        }

        ProjectMember member = projectMemberRepository
                .findFirstByProjectIdAndCompanyMember_CompanyMemberIdOrderByCreatedAtDesc(projectId, target.getCompanyMemberId())
                .orElse(null);
        if (member == null) {
            member = ProjectMember.create(projectId, target, role);
        } else {
            member.reactivate(role);
        }
        ProjectMember saved = projectMemberRepository.save(member);
        auditEventService.record(currentUserId, caller.getCompanyMemberId(), project.companyId(), projectId,
                "PROJECT_MEMBER_ADDED", "PROJECT_MEMBER", saved.getProjectMemberId(),
                Map.of("companyMemberId", target.getCompanyMemberId().toString(), "projectRole", role));
        return toResponse(saved);
    }

    @Transactional
    public void remove(UUID projectId, UUID projectMemberId, UUID currentUserId) {
        ProjectMembershipContext project = requireProject(projectId);
        CompanyMember caller = requireActiveCompanyMembership(project.companyId(), currentUserId);
        authorizeProjectManagement(projectId, caller);

        ProjectMember member = projectMemberRepository.findByProjectMemberIdAndProjectId(projectMemberId, projectId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.PROJECT_MEMBER_NOT_FOUND));
        if (member.getRemovedAt() != null) {
            throw new BusinessException(CommonErrorCode.PROJECT_MEMBER_NOT_ACTIVE);
        }
        UUID companyMemberId = member.getCompanyMember().getCompanyMemberId();
        member.remove(caller.getCompanyMemberId());
        projectMemberRepository.save(member);
        auditEventService.record(currentUserId, caller.getCompanyMemberId(), project.companyId(), projectId,
                "PROJECT_MEMBER_REMOVED", "PROJECT_MEMBER", member.getProjectMemberId(),
                Map.of("companyMemberId", companyMemberId.toString(), "projectRole", member.getProjectRole()));
    }

    private ProjectMembershipContext requireProject(UUID projectId) {
        return projectFacade.findMembershipContext(projectId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.PROJECT_NOT_FOUND));
    }

    private CompanyMember requireActiveCompanyMembership(UUID companyId, UUID userId) {
        return companyMemberRepository
                .findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(companyId, userId, "ACTIVE")
                .stream().findFirst()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.COMPANY_ACCESS_DENIED));
    }

    private void authorizeProjectRead(UUID projectId, CompanyMember caller) {
        if (RolePermissionService.canManageCompanyMembers(caller.getMemberRole())) {
            return;
        }
        if (!projectMemberRepository.existsByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(
                projectId, caller.getCompanyMemberId())) {
            throw new BusinessException(CommonErrorCode.PROJECT_MEMBER_ACCESS_DENIED);
        }
    }

    private void authorizeProjectManagement(UUID projectId, CompanyMember caller) {
        if (RolePermissionService.canManageCompanyMembers(caller.getMemberRole())) {
            return;
        }
        boolean isProjectManager = projectMemberRepository
                .findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, caller.getCompanyMemberId())
                .map(ProjectMember::getProjectRole)
                .map(role -> role.equalsIgnoreCase("PM") || role.equalsIgnoreCase("PROJECT_MANAGER"))
                .orElse(false);
        if (!isProjectManager) {
            throw new BusinessException(CommonErrorCode.PROJECT_MEMBER_MANAGEMENT_FORBIDDEN);
        }
    }

    private String normalizeProjectRole(String role) {
        String normalized = role.trim().toUpperCase(Locale.ROOT);
        if (!List.of("PM", "PROJECT_MANAGER", "APPROVER", "MEMBER", "DEVELOPER", "VIEWER").contains(normalized)) {
            throw new BusinessException(CommonErrorCode.PROJECT_ROLE_INVALID,
                    "허용 프로젝트 역할: PM, PROJECT_MANAGER, APPROVER, MEMBER, DEVELOPER, VIEWER");
        }
        return normalized;
    }

    private ProjectMemberResponse toResponse(ProjectMember member) {
        CompanyMember companyMember = member.getCompanyMember();
        UUID userId = companyMember.getUser() == null ? null : companyMember.getUser().getUserId();
        return new ProjectMemberResponse(member.getProjectMemberId(), member.getProjectId(),
                companyMember.getCompanyMemberId(), userId, companyMember.getMemberName(),
                companyMember.getMemberEmail(), companyMember.getMemberRole(), companyMember.getMemberStatus(),
                member.getProjectRole(), member.getCreatedAt());
    }
}
