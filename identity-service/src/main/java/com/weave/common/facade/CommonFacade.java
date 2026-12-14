package com.weave.common.facade;

import com.weave.common.dto.AuditRecord;
import com.weave.common.dto.ChangeRequestAction;
import com.weave.common.dto.MemberSummary;
import com.weave.common.dto.ProjectRole;
import com.weave.common.entity.CompanyMember;
import com.weave.common.entity.ProjectMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.common.service.AuditEventService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.common.integration.ProjectMembershipGateway;
import com.weave.common.service.RolePermissionService;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** G's public cross-module entry point. No common entity or repository is exposed to another module. */
@Component
@RequiredArgsConstructor
public class CommonFacade {

    private final CompanyMemberRepository companyMemberRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final AuditEventService auditEventService;
    private final ProjectMembershipGateway projectMembershipGateway;

    /** An active company member must have a current, non-removed project assignment. */
    @Transactional(readOnly = true)
    public void assertProjectAccess(UUID companyMemberId, UUID projectId) {
        requireActiveMember(companyMemberId);
        if (!projectMemberRepository.existsByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(
                projectId, companyMemberId)) throw new BusinessException(GlobalErrorCode.FORBIDDEN);
    }

    /** Shared external reads require an active administrator assigned to this project. */
    @Transactional(readOnly = true)
    public void assertCanShareProjectIntegration(UUID memberId, UUID projectId) {
        CompanyMember member = requireActiveMember(memberId);
        assertProjectAccess(memberId, projectId);
        assertProjectNotReadOnly(memberId, projectId);
        if (!java.util.Set.of("OWNER", "ADMIN", "COMPANY_ADMIN").contains(member.getMemberRole().toUpperCase(java.util.Locale.ROOT))) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        }
    }

    @Transactional(readOnly = true)
    public void assertProjectNotReadOnly(UUID memberId, UUID projectId) {
        requireActiveMember(memberId);
        if(projectMemberRepository.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, memberId).map(ProjectMember::getProjectRole).map(v -> "VIEWER".equalsIgnoreCase(v)).orElse(false))
            throw new BusinessException(com.weave.common.exception.ProjectPermissionErrorCode.PROJECT_READ_ONLY);
    }

    @Transactional(readOnly = true)
    public void assertAiAnalysisReadAccess(UUID companyMemberId, UUID projectId) {
        CompanyMember member = requireActiveMember(companyMemberId);
        if (RolePermissionService.canManageCompanyMembers(member.getMemberRole())) return;
        boolean projectMember = member.getCompany() != null
                && projectId != null
                && projectMembershipGateway.findCompanyId(projectId)
                .map(companyId -> member.getCompany().getCompanyId().equals(companyId))
                .orElse(false)
                && projectMemberRepository.existsByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(
                projectId, companyMemberId);
        if (!projectMember) throw new BusinessException(GlobalErrorCode.NOT_FOUND, "AI 분석을 찾을 수 없습니다.");
    }

    @Transactional(readOnly = true)
    public void validateProjectAccess(UUID companyMemberId, UUID projectId) { assertProjectAccess(companyMemberId, projectId); }

    @Transactional(readOnly = true)
    public void assertCanApprove(UUID companyMemberId, UUID projectId) {
        CompanyMember member = requireActiveMember(companyMemberId);
        assertProjectNotReadOnly(companyMemberId, projectId);
        assertProjectAccess(companyMemberId, projectId);
        if (!Boolean.TRUE.equals(member.getCanApprove())) throw new BusinessException(GlobalErrorCode.FORBIDDEN, "승인 권한이 없습니다.");
    }

    @Transactional(readOnly = true)
    public void validateAgreementApprovalPermission(UUID companyMemberId, UUID projectId) { assertCanApprove(companyMemberId, projectId); }

    @Transactional(readOnly = true)
    public void validateBillingProjectAccess(UUID companyMemberId, UUID projectId) { assertProjectAccess(companyMemberId, projectId); }

    @Transactional(readOnly = true)
    public void validateExecutionPermission(UUID companyMemberId, UUID projectId) { assertProjectManager(companyMemberId, projectId); }

    @Transactional(readOnly = true)
    public void validateAcceptancePermission(UUID companyMemberId, UUID projectId) { assertCanApprove(companyMemberId, projectId); }

    @Transactional(readOnly = true)
    public void validateInvoicePermission(UUID companyMemberId, UUID projectId) { assertProjectManager(companyMemberId, projectId); }

    @Transactional(readOnly = true)
    public void validateInvoiceIssuePermission(UUID companyMemberId, UUID projectId) { assertCanApprove(companyMemberId, projectId); }

    /** Creates or restores a project assignment in the caller transaction; active assignments are idempotent. */
    @Transactional
    public UUID addProjectMember(UUID companyId, UUID projectId, UUID companyMemberId,
                                 ProjectRole projectRole, UUID addedBy) {
        validateProjectMemberArguments(companyId, projectId, companyMemberId, projectRole, addedBy);
        UUID projectCompanyId = projectMembershipGateway.findCompanyId(projectId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
        if (!companyId.equals(projectCompanyId)) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "프로젝트 회사가 일치하지 않습니다.");
        return addProjectMemberAfterCompanyValidation(companyId, projectId, companyMemberId, projectRole, addedBy);
    }

    /** 프로젝트 서비스가 아직 커밋하지 않은 생성 중 프로젝트에 멤버를 등록한다. */
    @Transactional
    public UUID addProjectMemberForNewProject(UUID companyId, UUID projectId, UUID companyMemberId,
                                              ProjectRole projectRole, UUID addedBy) {
        validateProjectMemberArguments(companyId, projectId, companyMemberId, projectRole, addedBy);
        return addProjectMemberAfterCompanyValidation(companyId, projectId, companyMemberId, projectRole, addedBy);
    }

    private UUID addProjectMemberAfterCompanyValidation(UUID companyId, UUID projectId, UUID companyMemberId,
                                                        ProjectRole projectRole, UUID addedBy) {
        CompanyMember target = companyMemberRepository.findByCompanyMemberIdAndCompany_CompanyId(companyMemberId, companyId)
                .filter(member -> isActive(member.getMemberStatus()))
                .orElseThrow(() -> new BusinessException(CommonErrorCode.MEMBER_NOT_FOUND));
        CompanyMember actor = requireActiveMember(addedBy);
        if (!companyId.equals(actor.getCompany().getCompanyId())) throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        Optional<ProjectMember> active = projectMemberRepository.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, companyMemberId);
        if (active.isPresent()) return active.get().getProjectMemberId();
        ProjectMember membership = projectMemberRepository.findFirstByProjectIdAndCompanyMember_CompanyMemberIdOrderByCreatedAtDesc(projectId, companyMemberId)
                .orElseGet(() -> ProjectMember.create(projectId, target, projectRole.name()));
        if (membership.getProjectMemberId() != null) membership.reactivate(projectRole.name());
        return projectMemberRepository.save(membership).getProjectMemberId();
    }

    @Transactional(readOnly = true)
    public Optional<ProjectRole> getProjectRole(UUID projectId, UUID companyMemberId) {
        return projectMemberRepository.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, companyMemberId)
                .map(ProjectMember::getProjectRole).map(this::toProjectRole);
    }

    @Transactional(readOnly = true)
    public Set<UUID> getProjectIdsOf(UUID companyMemberId) {
        requireActiveMember(companyMemberId);
        return projectMemberRepository.findAllByCompanyMember_CompanyMemberIdAndRemovedAtIsNull(companyMemberId).stream()
                .map(ProjectMember::getProjectId).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** 회사 구성원이 된 시각 (초대받은 시각, 워크스페이스를 만든 사람은 만든 시각). 신규 변경 요청 알림 기준 */
    @Transactional(readOnly = true)
    public OffsetDateTime getMemberJoinedAt(UUID companyMemberId) {
        return requireActiveMember(companyMemberId).getCreatedAt();
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<MemberSummary>> getProjectManagers(Collection<UUID> projectIds) {
        List<UUID> ids = ids(projectIds); if (ids.isEmpty()) return Map.of();
        Map<UUID, List<MemberSummary>> result = new LinkedHashMap<>();
        for (ProjectMember member : projectMemberRepository.findAllByProjectIdInAndProjectRoleIgnoreCaseAndRemovedAtIsNull(ids, "PM")) {
            result.computeIfAbsent(member.getProjectId(), ignored -> new ArrayList<>()).add(summary(member.getCompanyMember()));
        }
        result.replaceAll((ignored, members) -> List.copyOf(members));
        return Map.copyOf(result);
    }

    /** Returns active and inactive members alike so past audit actors remain displayable. */
    @Transactional(readOnly = true)
    public Map<UUID, MemberSummary> getMemberSummaries(Collection<UUID> companyMemberIds) {
        List<UUID> ids = ids(companyMemberIds); if (ids.isEmpty()) return Map.of();
        Map<UUID, MemberSummary> result = new LinkedHashMap<>();
        companyMemberRepository.findAllById(ids).forEach(member -> result.put(member.getCompanyMemberId(), summary(member)));
        return Map.copyOf(result);
    }

    /** 프로젝트에 소속되고 활성 상태이며 승인 권한이 있는 구성원만 반환한다. */
    @Transactional(readOnly = true)
    public List<MemberSummary> getApprovers(UUID projectId) {
        return projectMemberRepository.findAllByProjectIdAndRemovedAtIsNull(projectId).stream()
                .map(ProjectMember::getCompanyMember)
                .filter(member -> isActive(member.getMemberStatus()) && Boolean.TRUE.equals(member.getCanApprove()))
                .map(this::summary)
                .toList();
    }

    @Transactional(readOnly = true)
    public void assertChangeRequestPermission(UUID companyMemberId, UUID projectId, ChangeRequestAction action) {
        if(action != ChangeRequestAction.READ) assertProjectNotReadOnly(companyMemberId, projectId);
        if (action == null) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "action은 필수입니다.");
        assertProjectAccess(companyMemberId, projectId);
        if (action != ChangeRequestAction.READ && action != ChangeRequestAction.CREATE) assertProjectManager(companyMemberId, projectId);
    }

    @Transactional(readOnly = true)
    public void validateAssignee(UUID projectId, UUID assigneeMemberId) { assertProjectAccess(assigneeMemberId, projectId); }

    /** Persists before/after/reason in G's audit table and participates in the caller transaction. */
    @Transactional
    public void recordAudit(AuditRecord record) {
        if (record == null) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "감사 기록은 필수입니다.");
        require(record.companyId(), "companyId"); require(record.targetId(), "targetId"); require(record.changedBy(), "changedBy");
        requireText(record.action(), "action"); requireText(record.targetType(), "targetType");
        CompanyMember actor = requireActiveMember(record.changedBy());
        if (!record.companyId().equals(actor.getCompany().getCompanyId())) throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("before", record.before() == null ? Map.of() : new LinkedHashMap<>(record.before()));
        details.put("after", record.after() == null ? Map.of() : new LinkedHashMap<>(record.after()));
        if (record.reason() != null) details.put("reason", record.reason());
        auditEventService.record(actor.getUser() == null ? null : actor.getUser().getUserId(), record.changedBy(), record.companyId(),
                record.projectId(), normalize(record.action()), normalize(record.targetType()), record.targetId(), details, record.occurredAt());
    }

    private void assertProjectManager(UUID companyMemberId, UUID projectId) {
        CompanyMember member = requireActiveMember(companyMemberId); assertProjectNotReadOnly(companyMemberId, projectId); assertProjectAccess(companyMemberId, projectId);
        boolean companyAdmin = "ADMIN".equalsIgnoreCase(member.getMemberRole()) || "OWNER".equalsIgnoreCase(member.getMemberRole());
        boolean pm = getProjectRole(projectId, companyMemberId).filter(role -> role == ProjectRole.PM).isPresent();
        if (!companyAdmin && !pm) throw new BusinessException(GlobalErrorCode.FORBIDDEN);
    }
    private CompanyMember requireActiveMember(UUID companyMemberId) {
        require(companyMemberId, "companyMemberId");
        // findByCompanyMemberId is intentionally pessimistic for membership activation writes.
        // Authorization is a read-only path and must not issue SELECT ... FOR UPDATE.
        CompanyMember member = companyMemberRepository.findById(companyMemberId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.UNAUTHORIZED));
        if (!isActive(member.getMemberStatus())) throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        return member;
    }
    private boolean isActive(String status) { return "ACTIVE".equalsIgnoreCase(status); }
    private MemberSummary summary(CompanyMember member) { return new MemberSummary(member.getCompanyMemberId(), member.getMemberName(), member.getMemberEmail()); }
    private ProjectRole toProjectRole(String role) { return "PROJECT_MANAGER".equalsIgnoreCase(role) ? ProjectRole.PM : ProjectRole.valueOf(role.toUpperCase(Locale.ROOT)); }
    private List<UUID> ids(Collection<UUID> values) { return values == null ? List.of() : values.stream().filter(java.util.Objects::nonNull).distinct().toList(); }
    private void require(UUID value, String name) { if (value == null) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, name + "은 필수입니다."); }
    private void validateProjectMemberArguments(UUID companyId, UUID projectId, UUID companyMemberId,
                                                ProjectRole projectRole, UUID addedBy) {
        require(companyId, "companyId");
        require(projectId, "projectId");
        require(companyMemberId, "companyMemberId");
        require(addedBy, "addedBy");
        if (projectRole == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "projectRole은 필수입니다.");
        }
    }
    private void requireText(String value, String name) { if (value == null || value.isBlank()) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, name + "은 필수입니다."); }
    private String normalize(String value) { return value.trim().toUpperCase(Locale.ROOT); }
}
