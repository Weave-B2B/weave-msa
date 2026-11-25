package com.weave.common.service;

import com.weave.common.dto.RolePermissionsResponse;
import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * G-21 first-cut policy map. Role taxonomy and actions are provisional until CN/team agreement.
 * Keep this mapping centralized so it can later be moved to policy data/configuration.
 */
@Service
public class RolePermissionService {
    private static final Map<String, List<String>> PERMISSIONS = buildPolicy();

    public RolePermissionsResponse getPermissions(String requestedRole) {
        String role = requestedRole == null ? "" : requestedRole.trim().toUpperCase(Locale.ROOT);
        List<String> actions = PERMISSIONS.get(role);
        if (actions == null) {
            throw new BusinessException(CommonErrorCode.ROLE_PERMISSION_UNKNOWN,
                    "지원하지 않는 역할입니다: " + requestedRole);
        }
        return new RolePermissionsResponse(role, actions, true);
    }

    public static boolean canManageCompanyMembers(String role) {
        if (role == null) return false;
        String normalized = role.trim().toUpperCase(Locale.ROOT);
        return normalized.equals("OWNER") || normalized.equals("ADMIN") || normalized.equals("COMPANY_ADMIN");
    }

    public static boolean canReadCompanyMembers(String role) {
        if (role == null) return false;
        List<String> actions = PERMISSIONS.get(role.trim().toUpperCase(Locale.ROOT));
        return actions != null && actions.contains("COMPANY_MEMBER_READ");
    }

    public static boolean isKnownRole(String role) {
        if (role == null) return false;
        return PERMISSIONS.containsKey(role.trim().toUpperCase(Locale.ROOT));
    }

    private static Map<String, List<String>> buildPolicy() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("OWNER", List.of("COMPANY_MEMBER_READ", "COMPANY_MEMBER_INVITE", "COMPANY_MEMBER_UPDATE",
                "PROJECT_MEMBER_READ", "PROJECT_MEMBER_ADD", "PROJECT_MEMBER_REMOVE", "AUDIT_READ",
                "ROLE_PERMISSION_READ", "PROJECT_READ", "CHANGE_REQUEST_READ", "CHANGE_REQUEST_CREATE",
                "AI_ANALYSIS_READ", "AI_ANALYSIS_RETRY", "APPROVAL_READ", "APPROVAL_DECIDE"));
        map.put("ADMIN", List.of("COMPANY_MEMBER_READ", "COMPANY_MEMBER_INVITE", "COMPANY_MEMBER_UPDATE",
                "PROJECT_MEMBER_READ", "PROJECT_MEMBER_ADD", "PROJECT_MEMBER_REMOVE", "AUDIT_READ",
                "ROLE_PERMISSION_READ", "PROJECT_READ", "CHANGE_REQUEST_READ", "CHANGE_REQUEST_CREATE",
                "AI_ANALYSIS_READ", "AI_ANALYSIS_RETRY", "APPROVAL_READ", "APPROVAL_DECIDE"));
        map.put("COMPANY_ADMIN", map.get("ADMIN"));
        map.put("PM", List.of("COMPANY_MEMBER_READ", "PROJECT_MEMBER_READ", "PROJECT_MEMBER_ADD",
                "PROJECT_MEMBER_REMOVE", "ROLE_PERMISSION_READ", "PROJECT_READ", "CHANGE_REQUEST_READ",
                "CHANGE_REQUEST_CREATE", "AI_ANALYSIS_READ", "AI_ANALYSIS_RETRY", "APPROVAL_READ"));
        map.put("APPROVER", List.of("COMPANY_MEMBER_READ", "ROLE_PERMISSION_READ", "PROJECT_READ", "CHANGE_REQUEST_READ",
                "APPROVAL_READ", "APPROVAL_DECIDE"));
        map.put("MEMBER", List.of("COMPANY_MEMBER_READ", "ROLE_PERMISSION_READ", "PROJECT_READ", "CHANGE_REQUEST_READ",
                "CHANGE_REQUEST_CREATE"));
        return Map.copyOf(map);
    }
}
