package com.weave.estimate.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/estimates")
@RequiredArgsConstructor
public class InternalEstimateMarginController {
    private final EstimateFacade estimateFacade;

    @GetMapping("/review-versions/{reviewVersionId}/current")
    public Exists current(@PathVariable UUID reviewVersionId, @RequestParam UUID requestId) {
        return new Exists(estimateFacade.isCurrentEstimateReview(requestId, reviewVersionId));
    }

    @GetMapping("/review-versions/{reviewVersionId}/summary")
    public EstimateSummaryResponse summary(@PathVariable UUID reviewVersionId,
                                            @RequestHeader("X-Actor-Member-Id") UUID actorMemberId) {
        return estimateFacade.getEstimateSummary(reviewVersionId, actorMemberId);
    }

    @PostMapping("/review-versions/{reviewVersionId}/calculation-current")
    public Exists calculationCurrent(@PathVariable UUID reviewVersionId, @RequestBody JsonNode pricing) {
        return new Exists(estimateFacade.isCalculationCurrent(reviewVersionId, pricing));
    }

    public record Exists(boolean exists) {}
}
