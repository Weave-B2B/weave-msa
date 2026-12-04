package com.weave.project.service;

import com.weave.project.integration.ProjectIdentityGateway.ProjectRole;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.entity.Project;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * A파트 권한 확인.
 * <ul>
 *   <li>회사 역할(ADMIN/PM/MEMBER): 실제로 확인한다</li>
 *   <li>프로젝트 역할(이 프로젝트의 멤버·PM인지): G ProjectIdentityGateway로 확인한다</li>
 * </ul>
 * 다른 회사의 프로젝트는 존재를 숨기기 위해 404(PROJECT_NOT_FOUND)로 응답한다.
 */
@Component
@RequiredArgsConstructor
public class ProjectAccessChecker {

    private final ProjectRepository projectRepository;
    private final ObjectProvider<ProjectIdentityGateway> projectIdentityGatewayProvider;

    public void requireCompanyRole(CurrentMember member, CompanyRole... roles) {
        if (!member.hasAnyRole(roles)) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        }
    }

    /** 같은 회사의 프로젝트 (프로젝트 역할 확인 없음) */
    public Project getProject(UUID projectId, CurrentMember member) {
        return projectRepository.findByProjectIdAndCompanyId(projectId, member.companyId())
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.NOT_FOUND));
    }

    /** 같은 회사의 프로젝트를 잠가서 조회 (버전 번호를 매기는 작업용) */
    public Project getProjectForUpdate(UUID projectId, CurrentMember member) {
        return projectRepository.findForUpdate(projectId, member.companyId())
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.NOT_FOUND));
    }

    /** 권한: 프로젝트 멤버 */
    public Project getProjectAsMember(UUID projectId, CurrentMember member) {
        Project project = getProject(projectId, member);
        checkProjectMember(project, member);
        return project;
    }

    /** 권한: 이 프로젝트의 PM */
    public Project getProjectAsPm(UUID projectId, CurrentMember member) {
        Project project = getProject(projectId, member);
        checkProjectPm(project, member);
        return project;
    }

    /** 권한: 이 프로젝트의 PM (프로젝트 잠금) */
    public Project getProjectAsPmForUpdate(UUID projectId, CurrentMember member) {
        Project project = getProjectForUpdate(projectId, member);
        checkProjectPm(project, member);
        return project;
    }

    /**
     * 권한: 문서·기준선 최종 화면의 기준선 변경 (#125, 정책 4) — 프로젝트를 잠가서 조회.
     * 판단 근거(BASELINE)를 바꾸는 변경은 이 프로젝트의 PM 또는 회사 관리자, 참고용만 추가하는 변경은 프로젝트 멤버도 가능.
     * 회사 관리자도 이 프로젝트에 배정된 멤버여야 한다 (프로젝트 밖에서는 조회도 변경도 하지 않는다).
     */
    public Project getProjectForBaselineChange(UUID projectId, CurrentMember member, boolean changesJudgment) {
        Project project = getProjectForUpdate(projectId, member);
        if (isCompanyAdmin(member)) {
            checkProjectMember(project, member);
            return project;
        }
        if (changesJudgment) {
            checkProjectPm(project, member);
        } else {
            checkProjectMember(project, member);
        }
        return project;
    }

    /**
     * 권한: 문서 검토 (#127, 정책 6) — 실행·후보 표시는 이 프로젝트의 PM 또는 회사 관리자, 조회는 프로젝트 멤버도 가능.
     * 회사 관리자도 이 프로젝트에 배정된 멤버여야 한다.
     */
    public Project getProjectForDocumentReview(UUID projectId, CurrentMember member, boolean changes) {
        Project project = getProject(projectId, member);
        if (isCompanyAdmin(member)) {
            checkProjectMember(project, member);
            return project;
        }
        if (changes) {
            checkProjectPm(project, member);
        } else {
            checkProjectMember(project, member);
        }
        return project;
    }

    /** Project rate overrides are managed by company admins or this project's PM. */
    public boolean canManageProjectRates(Project project, CurrentMember member) {
        return member.hasAnyRole(CompanyRole.ADMIN) || projectIdentityGateway()
                .getProjectRole(project.getProjectId(), member.companyMemberId())
                .filter(role -> role == ProjectRole.PM).isPresent();
    }

    public Project getProjectForRateChange(UUID projectId, CurrentMember member) {
        Project project = getProjectForUpdate(projectId, member);
        if (!canManageProjectRates(project, member)) throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        return project;
    }

    private static boolean isCompanyAdmin(CurrentMember member) {
        return member.hasAnyRole(CompanyRole.OWNER, CompanyRole.ADMIN, CompanyRole.COMPANY_ADMIN);
    }

    private void checkProjectMember(Project project, CurrentMember member) {
        projectIdentityGateway().assertProjectAccess(member.companyMemberId(), project.getProjectId());
    }

    private void checkProjectPm(Project project, CurrentMember member) {
        boolean isProjectManager = projectIdentityGateway()
                .getProjectRole(project.getProjectId(), member.companyMemberId())
                .filter(role -> role == ProjectRole.PM)
                .isPresent();
        if (!isProjectManager) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        }
    }

    private ProjectIdentityGateway projectIdentityGateway() {
        return projectIdentityGatewayProvider.getObject();
    }
}
