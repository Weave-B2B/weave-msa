package com.weave.estimate.service;

import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.global.exception.BusinessException;
import com.weave.estimate.dto.RateGrade;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import java.util.List;
import java.util.UUID;

final class EstimateRateSelection {

    private EstimateRateSelection() {
    }

    static RoleRate select(List<RoleRate> roleRates, UUID rateId, RateGrade grade, String role) {
        List<RoleRate> matches = roleRates.stream()
                .filter(rate -> rateId == null || rateId.equals(rate.roleRateId()))
                .filter(rate -> grade == null || grade == rate.grade())
                .toList();
        if (matches.size() > 1) {
            throw new BusinessException(EstimateErrorCode.ROLE_RATE_NOT_FOUND,
                    "직군에 여러 등급이 있습니다. 적용할 단가를 선택해주세요. " + role);
        }
        if (matches.isEmpty()) {
            throw new BusinessException(EstimateErrorCode.ROLE_RATE_NOT_FOUND,
                    "지정된 단가표에서 직군과 등급이 일치하는 단가를 찾을 수 없습니다. " + role);
        }
        return matches.getFirst();
    }
}
