package com.weave.project.service;

import com.weave.project.integration.ProjectChangeRequestGateway.ChangeRequestCount;
import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.project.integration.ProjectIdentityGateway.AuditRecord;
import com.weave.project.integration.ProjectIdentityGateway.ProjectRole;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.ProjectCreateRequest;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.dto.ProjectCreateResponse;
import com.weave.project.dto.ProjectDetailResponse;
import com.weave.project.dto.ProjectResponse;
import com.weave.project.dto.ProjectUpdateRequest;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.exception.RateCardUnitMismatchException;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A. 프로젝트 및 계약 기준선 — 프로젝트 (A-04, A-06, A-07). 목록·요약·내보내기는 ProjectListService
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final BaselineRepository baselineRepository;
    private final ProjectFacade projectFacade;
    private final ProjectAccessChecker accessChecker;
    private final ProjectIdentityGateway projectIdentityGateway;
    private final ProjectChangeRequestGateway projectChangeRequestGateway;

    /** A-04 프로젝트 등록: 활성 회사 구성원은 생성 가능하며 생성자는 프로젝트 PM으로 등록한다. */
    @Transactional
    public ProjectCreateResponse create(CurrentMember member, ProjectCreateRequest request) {
        accessChecker.requireCompanyRole(member, CompanyRole.OWNER, CompanyRole.ADMIN, CompanyRole.COMPANY_ADMIN,
                CompanyRole.PM, CompanyRole.APPROVER, CompanyRole.MEMBER);
        validatePeriod(request.startDate(), request.endDate());

        Project project = Project.create(member.companyId(), request.customerName().trim(),
                request.projectName().trim(),
                request.contractType() != null ? request.contractType() : ProjectCreateRequest.DEFAULT_CONTRACT_TYPE,
                request.startDate(), request.endDate(),
                request.projectCurrency() != null ? request.projectCurrency() : ProjectCreateRequest.DEFAULT_CURRENCY,
                member.companyMemberId());
        project.changeDisplayInfo(request.contractAmount(), blankToNull(request.companyRoleName()));
        project.changeProjectDescription(blankToNull(request.projectDescription()));
        project = projectRepository.save(project);
        UUID projectManagerId = request.pmCompanyMemberId() == null
                ? member.companyMemberId()
                : request.pmCompanyMemberId();
        projectIdentityGateway.addProjectMember(member.companyId(), project.getProjectId(), projectManagerId,
                ProjectRole.PM, member.companyMemberId());
        if (!projectManagerId.equals(member.companyMemberId())) {
            projectIdentityGateway.addProjectMember(member.companyId(), project.getProjectId(), member.companyMemberId(),
                    ProjectRole.PM, member.companyMemberId());
        }
        projectIdentityGateway.recordAudit(new AuditRecord(member.companyId(), project.getProjectId(), "PROJECT",
                project.getProjectId(), "CREATE", member.companyMemberId(), Map.of(), projectSnapshot(project),
                null, project.getCreatedAt()));
        return new ProjectCreateResponse(project.getProjectId(), project.getProjectStatus());
    }

    /** A-06 프로젝트 상세 (프로젝트 멤버) */
    @Transactional
    public ProjectDetailResponse get(UUID projectId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        Baseline baseline = baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)
                .orElse(null);
        RateCardResponse rateCard = null;
        ProjectDetailResponse.RateCardIssue rateCardIssue = null;
        try {
            rateCard = projectFacade.findCurrentRateCard(projectId).orElse(null);
        } catch (RateCardUnitMismatchException e) {
            rateCardIssue = new ProjectDetailResponse.RateCardIssue(e.getErrorCode().getCode(), e.getMessage());
        }
        ChangeRequestCount count = projectChangeRequestGateway.countChangeRequests(List.of(projectId))
                .getOrDefault(projectId, new ChangeRequestCount(0, 0));
        // TODO(B 연결): 요청 현황 상태별 건수 (확인 필요 / 내부 검토 / 고객 협의)
        ProjectDetailResponse.RequestStatus requestStatus = new ProjectDetailResponse.RequestStatus(
                null, null, null, count.openCount(), count.totalCount());
        // TODO(D·E 연결): 누적 변경 영향 (추가 공수·추가 비용·일정 영향)
        List<ProjectDetailResponse.ProjectManager> managers = projectIdentityGateway.getProjectManagers(List.of(projectId))
                .getOrDefault(projectId, List.of()).stream()
                .map(m -> new ProjectDetailResponse.ProjectManager(m.companyMemberId(), m.memberName()))
                .toList();
        return ProjectDetailResponse.of(project, managers, baseline, rateCard,
                ProjectDetailResponse.CumulativeImpact.notConnected(), requestStatus,
                new ProjectDetailResponse.Summary(count.totalCount(), java.math.BigDecimal.ZERO,
                        java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO), rateCardIssue);
    }

    /** A-07 프로젝트 수정 (이 프로젝트의 PM) */
    @Transactional
    public ProjectResponse update(UUID projectId, CurrentMember member, ProjectUpdateRequest request) {
        Project project = accessChecker.getProjectAsPm(projectId, member);
        Map<String, Object> before = projectSnapshot(project);

        LocalDate startDate = request.startDate() != null ? request.startDate() : project.getStartDate();
        LocalDate endDate = request.endDate() != null ? request.endDate() : project.getEndDate();
        validatePeriod(startDate, endDate);

        // 통화 변경은 "현재" 상태가 PREPARING일 때만 (같은 요청의 상태 변경보다 먼저 확인)
        if (request.projectCurrency() != null && !request.projectCurrency().equals(project.getProjectCurrency())) {
            if (!project.isPreparing()) {
                throw new BusinessException(ProjectErrorCode.CURRENCY_CHANGE_NOT_ALLOWED);
            }
            project.changeCurrency(request.projectCurrency());
        }
        if (request.customerName() != null) {
            project.changeCustomerName(request.customerName().trim());
        }
        if (request.projectName() != null) {
            project.changeProjectName(request.projectName().trim());
        }
        if (request.contractType() != null) {
            project.changeContractType(request.contractType());
        }
        if (request.companyRoleName() != null) {
            project.changeCompanyRoleName(blankToNull(request.companyRoleName()));
        }
        if (request.contractAmount() != null) {
            project.changeContractAmount(request.contractAmount());
        }
        project.changePeriod(startDate, endDate);
        if (request.projectStatus() != null) {
            project.changeStatus(request.projectStatus());
        }
        projectIdentityGateway.recordAudit(new AuditRecord(member.companyId(), projectId, "PROJECT", projectId,
                "UPDATE", member.companyMemberId(), before, projectSnapshot(project), null, null));
        return ProjectResponse.from(project);
    }

    private void validatePeriod(LocalDate startDate, LocalDate endDate) {
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "endDate: startDate와 같거나 이후여야 합니다.");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private Map<String, Object> projectSnapshot(Project project) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("customerName", project.getCustomerName());
        snapshot.put("projectName", project.getProjectName());
        snapshot.put("contractType", project.getContractType().name());
        snapshot.put("projectStatus", project.getProjectStatus().name());
        snapshot.put("startDate", project.getStartDate());
        snapshot.put("endDate", project.getEndDate());
        snapshot.put("projectCurrency", project.getProjectCurrency());
        snapshot.put("contractAmount", project.getContractAmount());
        snapshot.put("companyRoleName", project.getCompanyRoleName());
        return snapshot;
    }
}
