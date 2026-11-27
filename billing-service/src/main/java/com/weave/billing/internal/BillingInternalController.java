package com.weave.billing.internal;

import com.weave.billing.dto.ProjectUnbilledSummary;
import com.weave.billing.facade.BillingFacade;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class BillingInternalController {
    private final BillingFacade facade;
    public record Request(@NotNull List<UUID> projectIds) {
    }

    @PostMapping("/internal/v1/billing/projects/unbilled-summaries")
    public Map<UUID, List<ProjectUnbilledSummary>> summaries(@Valid @RequestBody Request request) {
        return facade.getProjectUnbilledSummaries(request.projectIds());
    }
}
