package com.weave.project.dto;

import java.util.UUID;

/**
 * ProjectFacade.getProjectBillingInfo: 청구 문서용 프로젝트 정보 (F).
 * 공급자 정보는 company(G) 데이터라 companyId로 G에서 조회한다.
 */
public record ProjectBillingInfo(
        UUID projectId,
        UUID companyId,
        String projectName,
        String customerName,
        String currency
) {
}
