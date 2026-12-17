package com.weave.identity.internal.controller;

import com.weave.common.dto.AuditRecord;
import com.weave.common.dto.MemberSummary;
import com.weave.common.dto.ProjectRole;
import com.weave.common.facade.CommonFacade;
import com.weave.common.facade.RolePermissionFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.identity.internal.dto.AuditRecordRequest;
import com.weave.identity.internal.dto.ProjectManagersRequest;
import com.weave.identity.internal.dto.MemberSummariesRequest;
import com.weave.identity.internal.dto.ProjectMemberRequest;
import com.weave.identity.internal.dto.ProjectPermissionCheckRequest;
import com.weave.identity.internal.dto.ChangeRequestPermissionRequest;
import com.weave.identity.internal.dto.AssigneeValidationRequest;
import com.weave.common.dto.ChangeRequestAction;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/auth")
@RequiredArgsConstructor
public class InternalProjectAccessController {
    private final CommonFacade commonFacade;
    private final RolePermissionFacade rolePermissionFacade;

    @PostMapping("/change-request-permissions/check")
    public ResponseEntity<Void> changeRequestPermission(@Valid @RequestBody ChangeRequestPermissionRequest request) {
        final ChangeRequestAction action;
        try { action = ChangeRequestAction.valueOf(request.action().trim().toUpperCase()); }
        catch (IllegalArgumentException exception) { throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "action은 READ, CREATE, UPDATE, ASSIGN, ANALYZE 중 하나여야 합니다."); }
        commonFacade.assertChangeRequestPermission(request.companyMemberId(), request.projectId(), action);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/assignees/validate")
    public ResponseEntity<Void> validateAssignee(@Valid @RequestBody AssigneeValidationRequest request) {
        commonFacade.validateAssignee(request.projectId(), request.assigneeMemberId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/project-permissions/check")
    public ResponseEntity<Void> check(@Valid @RequestBody ProjectPermissionCheckRequest request) {
        switch (request.permission().trim().toUpperCase()) {
            case "ACCESS" -> {
                requireProjectId(request.projectId());
                commonFacade.assertProjectAccess(request.companyMemberId(), request.projectId());
            }
            case "APPROVE" -> {
                requireProjectId(request.projectId());
                commonFacade.assertCanApprove(request.companyMemberId(), request.projectId());
            }
            case "MANAGE" -> {
                requireProjectId(request.projectId());
                commonFacade.validateExecutionPermission(request.companyMemberId(), request.projectId());
            }
            case "AI_ANALYSIS_READ" -> commonFacade.assertAiAnalysisReadAccess(request.companyMemberId(), request.projectId());
            case "SHARE_PROJECT_INTEGRATION" -> {
                requireProjectId(request.projectId());
                commonFacade.assertCanShareProjectIntegration(request.companyMemberId(), request.projectId());
            }
            // 사용자 토큰 없이 들어온 서비스 내부 호출(AI 서버의 최종 승인 등)에서 읽기 전용(VIEWER)이 아닌지 확인한다
            case "WRITE" -> {
                requireProjectId(request.projectId());
                commonFacade.assertProjectNotReadOnly(request.companyMemberId(), request.projectId());
            }
            // 원가 보기: 회사 관리자 또는 권한 설정에서 허용한 프로젝트 역할
            case "COST_READ" -> {
                requireProjectId(request.projectId());
                rolePermissionFacade.assertCanReadCost(request.companyMemberId(), request.projectId());
            }
            default -> throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "permission은 ACCESS, APPROVE, MANAGE, AI_ANALYSIS_READ, WRITE, COST_READ 중 하나여야 합니다.");
        }
        return ResponseEntity.noContent().build();
    }

    private void requireProjectId(UUID projectId) {
        if (projectId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "projectId은 필수입니다.");
        }
    }

    @PostMapping("/project-members")
    public Map<String, UUID> addMember(@Valid @RequestBody ProjectMemberRequest request) {
        UUID projectMemberId = commonFacade.addProjectMemberForNewProject(
                request.companyId(), request.projectId(), request.companyMemberId(), request.role(), request.addedBy());
        return Map.of("projectMemberId", projectMemberId);
    }

    @GetMapping("/project-members/role")
    public ResponseEntity<Map<String, ProjectRole>> role(@RequestParam UUID projectId, @RequestParam UUID companyMemberId) {
        return commonFacade.getProjectRole(projectId, companyMemberId)
                .map(value -> ResponseEntity.ok(Map.of("role", value)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/members/{companyMemberId}/project-ids")
    public List<UUID> projectIds(@PathVariable UUID companyMemberId) {
        return List.copyOf(commonFacade.getProjectIdsOf(companyMemberId));
    }

    @GetMapping("/members/{companyMemberId}/joined-at")
    public Map<String, String> joinedAt(@PathVariable UUID companyMemberId) {
        // ISO-8601 문자열로 고정한다 (직렬화 설정에 따라 숫자 타임스탬프로 바뀌지 않게)
        return Map.of("joinedAt", commonFacade.getMemberJoinedAt(companyMemberId).toString());
    }

    @PostMapping("/project-managers/query")
    public Map<UUID, List<MemberSummary>> managers(@Valid @RequestBody ProjectManagersRequest request) {
        return commonFacade.getProjectManagers(request.projectIds());
    }

    @PostMapping("/members/summaries/query")
    public Map<UUID, MemberSummary> memberSummaries(@Valid @RequestBody MemberSummariesRequest request) {
        return commonFacade.getMemberSummaries(request.companyMemberIds());
    }

    @GetMapping("/projects/{projectId}/approvers")
    public List<MemberSummary> approvers(@PathVariable UUID projectId) {
        return commonFacade.getApprovers(projectId);
    }

    @PostMapping("/audits")
    public ResponseEntity<Void> audit(@Valid @RequestBody AuditRecordRequest request) {
        commonFacade.recordAudit(new AuditRecord(
                request.companyId(), request.projectId(), request.targetType(), request.targetId(),
                request.action(), request.changedBy(), request.before(), request.after(), request.reason(),
                request.occurredAt()));
        return ResponseEntity.noContent().build();
    }
}
