package com.weave.run.integration;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/** Run 계산 컨텍스트가 필요로 하는 프로젝트 정보. 프로젝트 구현·DTO를 공유하지 않는다. */
public interface RunProjectGateway {
    Optional<RateCardView> findRateCardById(UUID projectId, UUID rateCardVersionId);

    Optional<RateCardView> findCurrentRateCard(UUID projectId);
    UUID getCurrentBaselineId(UUID projectId);
    BaselineSummary getBaselineSummary(UUID baselineId);

    Optional<WorkbookReference> findCurrentImpactWorkbook(UUID projectId);

    void assertImpactWorkbookCurrent(UUID projectId, UUID documentVersionId, String sha256);

    record RateCardView(UUID rateCardVersionId, LocalDate rateEffectiveDate) {}

    record WorkbookReference(UUID documentVersionId, String sha256) {}
    record BaselineSummary(UUID baselineId, LocalDate baselineEffectiveDate) {}
}
