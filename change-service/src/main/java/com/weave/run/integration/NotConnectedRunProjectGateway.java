package com.weave.run.integration;

import com.weave.run.exception.RunErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedRunProjectGateway implements RunProjectGateway {
    private BusinessException unavailable() { return new BusinessException(RunErrorCode.EXTERNAL_NOT_CONNECTED); }
    public Optional<RateCardView> findRateCardById(UUID project, UUID rateCard) { throw unavailable(); }
    public Optional<RateCardView> findCurrentRateCard(UUID project) { throw unavailable(); }
    public UUID getCurrentBaselineId(UUID project) { throw unavailable(); }
    public BaselineSummary getBaselineSummary(UUID baseline) { throw unavailable(); }
    public Optional<WorkbookReference> findCurrentImpactWorkbook(UUID project) { throw unavailable(); }
    public void assertImpactWorkbookCurrent(UUID project, UUID version, String sha256) { throw unavailable(); }
}
