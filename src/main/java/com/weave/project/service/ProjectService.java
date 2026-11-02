package com.weave.project.service;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.ProjectCreateRequest;
import com.weave.project.dto.ProjectCreateResponse;
import com.weave.project.dto.ProjectDetailResponse;
import com.weave.project.dto.ProjectResponse;
import com.weave.project.dto.ProjectUpdateRequest;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.ProjectRepository;
import com.weave.project.repository.RateCardVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A. 프로젝트 및 계약 기준선 — 프로젝트 (A-04, A-06, A-07)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final BaselineRepository baselineRepository;
    private final RateCardVersionRepository rateCardVersionRepository;
    private final ProjectAccessChecker accessChecker;

    /** A-04 프로젝트 등록 (회사 역할 ADMIN·PM) */
    @Transactional
    public ProjectCreateResponse create(CurrentMember member, ProjectCreateRequest request) {
        accessChecker.requireCompanyRole(member, CompanyRole.ADMIN, CompanyRole.PM);
        validatePeriod(request.startDate(), request.endDate());

        Project project = projectRepository.save(Project.create(member.companyId(), request.customerName().trim(),
                request.projectName().trim(), request.contractType(), request.startDate(), request.endDate(),
                request.projectCurrency(), member.companyMemberId()));
        // TODO(G 연결): project_member에 PM 등록 (pmCompanyMemberId, 비우면 등록한 본인)
        return new ProjectCreateResponse(project.getProjectId(), project.getProjectStatus());
    }

    /** A-06 프로젝트 상세 (프로젝트 멤버) */
    public ProjectDetailResponse get(UUID projectId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        Baseline baseline = baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)
                .orElse(null);
        RateCardVersion rateCard = rateCardVersionRepository
                .findFirstByProjectAndRateEffectiveDateLessThanEqualOrderByRateCardVersionNoDesc(project, BusinessTime.today())
                .orElse(null);
        // TODO(B 연결): summary 집계 — ChangeRequestFacade.countChangeRequests (dev에 있음)
        // TODO(E 연결, 보류): summary 집계 — AgreementFacade.sumAgreementAmounts (E 미구현)
        // TODO(F 연결, 보류): summary 집계 — BillingFacade.sumBillingAmounts (F 미구현)
        return ProjectDetailResponse.of(project, baseline, rateCard, ProjectDetailResponse.Summary.empty());
    }

    /** A-07 프로젝트 수정 (이 프로젝트의 PM) */
    @Transactional
    public ProjectResponse update(UUID projectId, CurrentMember member, ProjectUpdateRequest request) {
        Project project = accessChecker.getProjectAsPm(projectId, member);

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
        project.changePeriod(startDate, endDate);
        if (request.projectStatus() != null) {
            project.changeStatus(request.projectStatus());
        }
        return ProjectResponse.from(project);
    }

    private void validatePeriod(LocalDate startDate, LocalDate endDate) {
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "endDate: startDate와 같거나 이후여야 합니다.");
        }
    }
}
