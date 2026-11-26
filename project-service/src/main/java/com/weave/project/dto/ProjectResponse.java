package com.weave.project.dto;

import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.ProjectStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A-07 응답 */
public record ProjectResponse(
        UUID projectId,
        String customerName,
        String projectName,
        String companyRoleName,
        BigDecimal contractAmount,
        ContractType contractType,
        ProjectStatus projectStatus,
        LocalDate startDate,
        LocalDate endDate,
        String projectCurrency,
        OffsetDateTime createdAt,
        UUID createdBy
) {
    public static ProjectResponse from(Project p) {
        return new ProjectResponse(p.getProjectId(), p.getCustomerName(), p.getProjectName(), p.getCompanyRoleName(),
                p.getContractAmount(), p.getContractType(), p.getProjectStatus(), p.getStartDate(),
                p.getEndDate(), p.getProjectCurrency(), p.getCreatedAt(), p.getCreatedBy());
    }
}
