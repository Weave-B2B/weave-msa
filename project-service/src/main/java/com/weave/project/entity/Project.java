package com.weave.project.entity;

import com.weave.global.util.BusinessTime;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.ProjectStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * project — A파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "project")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    // FK -> company (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "customer_name", nullable = false, length = 255)
    private String customerName;

    @Column(name = "project_name", nullable = false, length = 255)
    private String projectName;

    @Column(name = "project_description", columnDefinition = "text")
    private String projectDescription;

    @Enumerated(EnumType.STRING)
    @Column(name = "contract_type", nullable = false, length = 30)
    private ContractType contractType;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "project_currency", nullable = false, length = 3)
    private String projectCurrency;

    // ---- 화면 기준 추가 컬럼 (ERD 반영 필요) ----

    /** 총 계약 금액 (프로젝트 통화 기준). 화면 "총 계약 금액" */
    @Column(name = "contract_amount", precision = 18, scale = 2)
    private BigDecimal contractAmount;

    /** 이 프로젝트에서 우리 회사의 역할 (예: SI 업체, 수행사, 발주사). 안내용, 권한과 무관 */
    @Column(name = "company_role_name", length = 50)
    private String companyRoleName;

    @Enumerated(EnumType.STRING)
    @Column(name = "project_status", nullable = false, length = 30)
    private ProjectStatus projectStatus;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    public static Project create(UUID companyId, String customerName, String projectName, ContractType contractType,
                                 LocalDate startDate, LocalDate endDate, String projectCurrency, UUID createdBy) {
        Project project = new Project();
        project.companyId = companyId;
        project.customerName = customerName;
        project.projectName = projectName;
        project.contractType = contractType;
        project.startDate = startDate;
        project.endDate = endDate;
        project.projectCurrency = projectCurrency;
        project.projectStatus = ProjectStatus.PREPARING;
        project.createdAt = BusinessTime.now();
        project.createdBy = createdBy;
        return project;
    }

    /** 화면 기준 추가 정보 (계약 금액·회사의 역할) */
    public void changeDisplayInfo(BigDecimal contractAmount, String companyRoleName) {
        this.contractAmount = contractAmount;
        this.companyRoleName = companyRoleName;
    }

    public void changeContractAmount(BigDecimal contractAmount) {
        this.contractAmount = contractAmount;
    }

    public void changeCompanyRoleName(String companyRoleName) {
        this.companyRoleName = companyRoleName;
    }

    /** 홈 탭 "진행 중" (준비 중 포함) */
    public boolean isOngoing() {
        return projectStatus == ProjectStatus.PREPARING || projectStatus == ProjectStatus.IN_PROGRESS;
    }

    public boolean isPreparing() {
        return projectStatus == ProjectStatus.PREPARING;
    }

    public void changeCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public void changeProjectDescription(String projectDescription) {
        this.projectDescription = projectDescription;
    }

    public void changeProjectName(String projectName) {
        this.projectName = projectName;
    }

    public void changeContractType(ContractType contractType) {
        this.contractType = contractType;
    }

    public void changePeriod(LocalDate startDate, LocalDate endDate) {
        this.startDate = startDate;
        this.endDate = endDate;
    }

    /** 통화 변경 가능 여부(PREPARING)는 서비스에서 먼저 확인한다 */
    public void changeCurrency(String projectCurrency) {
        this.projectCurrency = projectCurrency;
    }

    public void changeStatus(ProjectStatus projectStatus) {
        this.projectStatus = projectStatus;
    }
}
