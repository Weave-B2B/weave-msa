package com.weave.common.service;

import com.weave.common.dto.RolePermissionSettings;
import com.weave.common.dto.RolePermissionSettings.RoleSetting;
import com.weave.common.entity.CompanyMember;
import com.weave.common.entity.CompanyRolePermission;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.CompanyRolePermissionRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 회사별 프로젝트 역할 노출 권한(원가 보기 등). 회사 관리자는 항상 허용, 프로젝트 역할은 설정값(없으면 기본값)을 따른다 */
@Service
@RequiredArgsConstructor
public class RolePermissionSettingService {
    public static final String COST_READ = "COST_READ";

    /** 설정 가능한 프로젝트 역할 (표시 순서) */
    static final List<String> ROLES = List.of("PM", "APPROVER", "MEMBER", "DEVELOPER", "VIEWER");
    /** 권한별 기본 허용 역할. 설정을 저장한 적 없는 회사에 적용된다 */
    private static final Map<String, List<String>> DEFAULTS = Map.of(COST_READ, List.of("PM"));

    private final CompanyMemberRepository companyMemberRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final CompanyRolePermissionRepository repository;
    private final AuditEventService auditEventService;

    @Transactional(readOnly = true)
    public RolePermissionSettings get(UUID companyId, UUID userId, String permission) {
        String key = permissionKey(permission);
        requireActiveMembership(companyId, userId);
        return settings(companyId, key);
    }

    @Transactional
    public RolePermissionSettings update(UUID companyId, UUID userId, String permission,
                                         RolePermissionSettings.UpdateRequest request) {
        String key = permissionKey(permission);
        CompanyMember caller = requireActiveMembership(companyId, userId);
        if (!RolePermissionService.canManageCompanyMembers(caller.getMemberRole())) {
            throw new BusinessException(CommonErrorCode.COMPANY_MEMBER_MANAGEMENT_FORBIDDEN, "권한 설정은 관리자만 변경할 수 있습니다.");
        }
        Map<String, Boolean> before = allowedByRole(companyId, key);
        Map<String, Boolean> after = new LinkedHashMap<>(before);
        for (RoleSetting setting : request.roles()) {
            String role = roleKey(setting.role());
            CompanyRolePermission row = repository.findByCompanyIdAndPermissionAndProjectRole(companyId, key, role)
                    .orElseGet(() -> CompanyRolePermission.create(companyId, key, role));
            row.change(setting.allowed(), caller.getCompanyMemberId());
            repository.save(row);
            after.put(role, setting.allowed());
        }
        if (!after.equals(before)) {
            auditEventService.record(userId, caller.getCompanyMemberId(), companyId, null,
                    "ROLE_PERMISSION_UPDATED", "COMPANY", companyId,
                    Map.of("permission", key, "before", before, "after", after));
        }
        return toSettings(key, after);
    }

    /** 프로젝트에 배정된 활성 구성원만 대상. 회사 관리자는 항상, 그 외는 프로젝트 역할 설정에 따른다 */
    @Transactional(readOnly = true)
    public boolean canReadCost(UUID companyMemberId, UUID projectId) {
        if (companyMemberId == null || projectId == null) throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        CompanyMember member = companyMemberRepository.findById(companyMemberId)
                .filter(found -> "ACTIVE".equalsIgnoreCase(found.getMemberStatus()))
                .orElse(null);
        if (member == null) return false;
        var assignment = projectMemberRepository.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(projectId, companyMemberId);
        if (assignment.isEmpty()) return false;
        if (RolePermissionService.canManageCompanyMembers(member.getMemberRole())) return true;
        String role = normalizeRole(assignment.get().getProjectRole());
        if (!ROLES.contains(role)) return false;
        return repository.findByCompanyIdAndPermissionAndProjectRole(member.getCompany().getCompanyId(), COST_READ, role)
                .map(CompanyRolePermission::isAllowed)
                .orElseGet(() -> DEFAULTS.get(COST_READ).contains(role));
    }

    private RolePermissionSettings settings(UUID companyId, String key) {
        return toSettings(key, allowedByRole(companyId, key));
    }

    private Map<String, Boolean> allowedByRole(UUID companyId, String key) {
        Map<String, Boolean> allowed = new LinkedHashMap<>();
        for (String role : ROLES) allowed.put(role, DEFAULTS.get(key).contains(role));
        for (CompanyRolePermission row : repository.findAllByCompanyIdAndPermission(companyId, key)) {
            if (allowed.containsKey(row.getProjectRole())) allowed.put(row.getProjectRole(), row.isAllowed());
        }
        return allowed;
    }

    private RolePermissionSettings toSettings(String key, Map<String, Boolean> allowed) {
        return new RolePermissionSettings(key, allowed.entrySet().stream()
                .map(entry -> new RoleSetting(entry.getKey(), entry.getValue())).toList());
    }

    private CompanyMember requireActiveMembership(UUID companyId, UUID userId) {
        return companyMemberRepository.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(
                        companyId, userId, "ACTIVE").stream().findFirst()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.COMPANY_ACCESS_DENIED));
    }

    private String permissionKey(String permission) {
        String key = permission == null ? "" : permission.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if (!DEFAULTS.containsKey(key)) throw new BusinessException(GlobalErrorCode.NOT_FOUND, "지원하지 않는 권한입니다: " + permission);
        return key;
    }

    private String roleKey(String role) {
        String key = normalizeRole(role);
        if (!ROLES.contains(key)) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "설정할 수 없는 역할입니다: " + role);
        return key;
    }

    private static String normalizeRole(String role) {
        String key = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
        return "PROJECT_MANAGER".equals(key) ? "PM" : key;
    }
}
