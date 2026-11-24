package com.weave.estimate.config;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 계산식 v1 정책 기본값(app.calc.*). PD·CN 확정 전까지는 합성 가정값이며 policyStatus가 CONFIRMED가 아니면
 * 계산 결과에 잠정(provisional) 표시가 붙는다. requireConfirmedPolicy=true면 잠정 결과로는 협의안을 만들 수 없다.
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
        policyStatus = policyStatus == null || policyStatus.isBlank() ? "SYNTHETIC" : policyStatus;
        vatTaxable = vatTaxable == null || vatTaxable;
        vatRatio = vatRatio == null ? new BigDecimal("0.10") : vatRatio;
        vatRounding = vatRounding == null || vatRounding.isBlank() ? "HALF_UP" : vatRounding;
        requireConfirmedPolicy = requireConfirmedPolicy == null || requireConfirmedPolicy;
    }
}
