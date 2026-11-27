package com.weave.project.integration;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface ProjectBillingGateway {
    Map<UUID, List<UnbilledSummary>> getProjectUnbilledSummaries(List<UUID> projectIds);

    record UnbilledSummary(String currency, BigDecimal amount, long billableCount) {}
}
