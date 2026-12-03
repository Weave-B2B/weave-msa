package com.weave.project.dto;

import com.weave.project.entity.enums.ContractType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A-04 프로젝트 등록 (M-01) — 고객사, 프로젝트명, 담당 PM, 계약 유형, 계약 기간, 통화, 상태(PREPARING) 저장.
 * 계약 유형·통화는 화면에 입력칸이 없어 선택값이고, 비우면 FIXED_PRICE·KRW로 저장한다.
 * 담당 PM은 텍스트가 아니라 G 프로젝트 멤버(PM)로 지정한다 (권한·승인 판단에 쓰임).
 */
public record ProjectCreateRequest(
        @NotBlank @Size(max = 255) String projectName,
        /** 고객사 / 수행사 이름 */
        @NotBlank @Size(max = 255) String customerName,
        /** 회사의 역할 (예: SI 업체) */
        @Size(max = 50) String companyRoleName,
        LocalDate startDate,
        LocalDate endDate,
        /** 총 계약 금액 */
        @PositiveOrZero @Digits(integer = 16, fraction = 2) BigDecimal contractAmount,
        ContractType contractType,
        @Pattern(regexp = "^[A-Z]{3}$", message = "대문자 3자리여야 합니다.") String projectCurrency,
        /** 담당 PM (M-01) — G 프로젝트 멤버 PM으로 지정할 회사 구성원. 비우면 등록한 본인 */
        UUID pmCompanyMemberId,
        /** 선택 입력: 프로젝트 목적·범위 설명. 계약 기준선과 별개다. */
        @Size(max = 5000) String projectDescription
) {
    public static final ContractType DEFAULT_CONTRACT_TYPE = ContractType.FIXED_PRICE;
    public static final String DEFAULT_CURRENCY = "KRW";
}
