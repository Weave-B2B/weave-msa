package com.weave.project.service;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.project.dto.JobRoleCreateRequest;
import com.weave.project.dto.JobRoleCreateResponse;
import com.weave.project.dto.JobRoleListResponse;
import com.weave.project.dto.JobRoleResponse;
import com.weave.project.entity.JobRole;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.JobRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;

/**
 * A. 직무 (A-28, A-29) — 회사 단위
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobRoleService {

    private final JobRoleRepository jobRoleRepository;
    private final ProjectAccessChecker accessChecker;

    /** A-29 직무 등록 (회사 역할 ADMIN) */
    @Transactional
    public JobRoleCreateResponse create(CurrentMember member, JobRoleCreateRequest request) {
        accessChecker.requireCompanyRole(member, CompanyRole.ADMIN);
        jobRoleRepository.ensureCompanyLock(member.companyId());
        jobRoleRepository.lockCompany(member.companyId());
        if (jobRoleRepository.existsByCompanyIdAndJobRoleCode(member.companyId(), request.jobRoleCode())) {
            throw new BusinessException(ProjectErrorCode.JOB_ROLE_CODE_DUPLICATED);
        }
        JobRole jobRole = jobRoleRepository.save(
                JobRole.create(member.companyId(), request.jobRoleCode(), request.jobRoleName().trim()));
        return new JobRoleCreateResponse(jobRole.getJobRoleId());
    }

    /** A-28 직무 목록 (로그인) — PM, UX, FE, BE, QA 순서 */
    public JobRoleListResponse list(CurrentMember member) {
        return new JobRoleListResponse(jobRoleRepository.findByCompanyId(member.companyId()).stream()
                .sorted(Comparator.comparing(JobRole::getJobRoleCode))
                .map(JobRoleResponse::from)
                .toList());
    }
}
