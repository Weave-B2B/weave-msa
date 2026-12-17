package com.weave.estimate.config;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 계산식 v1 정책 기본값(app.calc.*). 영향 산정은 인건비 기준이며 계산 정책 상태·경비 검토 여부는 잠정 사유가 아니다.
 * requireConfirmedPolicy=true면 남은 잠정 사유(원가 미입력)가 있는 결과로는 협의안을 만들 수 없다.
 */
@ConfigurationProperties(prefix = "app.calc")
public record CalcPolicyProperties(
        String policyStatus,
        Boolean vatTaxable,
        BigDecimal vatRatio,
        String vatRounding,
        BigDecimal contingencyRatio,
        BigDecimal dailyEffectiveHours,
        Boolean requireConfirmedPolicy
) {
    public CalcPolicyProperties {
        // 계산 정책 확정 절차는 없다: 부가세 등은 견적 화면에서 PM이 정하므로 상태를 기록용으로만 둔다.
        policyStatus = policyStatus == null || policyStatus.isBlank() ? "CONFIRMED" : policyStatus;
        vatTaxable = vatTaxable == null || vatTaxable;
        vatRatio = vatRatio == null ? new BigDecimal("0.10") : vatRatio;
        vatRounding = vatRounding == null || vatRounding.isBlank() ? "HALF_UP" : vatRounding;
        requireConfirmedPolicy = requireConfirmedPolicy == null || requireConfirmedPolicy;
    }
}
