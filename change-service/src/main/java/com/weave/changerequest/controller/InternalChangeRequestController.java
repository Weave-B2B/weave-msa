package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ChangeRequestCountsResponse;
import com.weave.changerequest.dto.CountResponse;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.weave.changerequest.service.ReanalysisMarker;
import com.weave.run.facade.OrchestrationFacade;
import java.time.OffsetDateTime;

@RestController
@RequestMapping("/internal/v1/change-requests")
public class InternalChangeRequestController {
    private final ChangeRequestFacade changeRequestFacade;
    private final ReanalysisMarker reanalysisMarker;
    private final OrchestrationFacade orchestrationFacade;
    public InternalChangeRequestController(ChangeRequestFacade changeRequestFacade, ReanalysisMarker reanalysisMarker,
                                           OrchestrationFacade orchestrationFacade) {
        this.changeRequestFacade = changeRequestFacade;
        this.reanalysisMarker = reanalysisMarker;
        this.orchestrationFacade = orchestrationFacade;
    }

    @PostMapping("/baseline-changed")
    public Map<String, Long> baselineChanged(@Valid @RequestBody BaselineChangedRequest request) {
        return Map.of("markedCount", reanalysisMarker.markForBaselineChange(request.projectId(), request.previousBaselineId()));
    }

    @PostMapping("/counts")
    public Map<UUID, ChangeRequestCountsResponse> counts(@Valid @RequestBody ProjectIdsRequest request) {
        return changeRequestFacade.countChangeRequests(request.projectIds()).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> new ChangeRequestCountsResponse(
                        entry.getValue().openCount(), entry.getValue().totalCount(), entry.getValue().openChangeCount())));
    }

    @GetMapping("/reanalysis-targets/count")
    public ResponseEntity<CountResponse> reanalysisCount(@RequestParam @NotNull UUID baselineId) {
        return ResponseEntity.ok(new CountResponse(changeRequestFacade.countReanalysisTargets(baselineId)));
    }

    @GetMapping("/{requestId}/current-review-items")
    public CurrentReviewItems currentReviewItems(@PathVariable UUID requestId) {
        return changeRequestFacade.getCurrentReviewItems(requestId);
    }

    @GetMapping("/request-items/{requestItemId}/context")
    public com.weave.changerequest.dto.RequestItemContext requestItemContext(@PathVariable UUID requestItemId) {
        return changeRequestFacade.getRequestItemContext(requestItemId);
    }

    @GetMapping("/{requestId}/review-versions/{reviewVersionId}")
    public com.weave.changerequest.dto.ReviewDetailResponse reviewDetail(
            @PathVariable UUID requestId, @PathVariable UUID reviewVersionId, @RequestParam UUID projectId) {
        return changeRequestFacade.getReviewDetail(projectId, requestId, reviewVersionId);
    }

    @GetMapping("/{requestId}/impact-invalidated")
    public Exists impactInvalidated(@PathVariable UUID requestId) {
        return new Exists(orchestrationFacade.hasInvalidatedImpact(requestId));
    }

    public record Exists(boolean exists) {}

    public record ProjectIdsRequest(@NotNull List<@NotNull UUID> projectIds) {
    }
    public record BaselineChangedRequest(@NotNull UUID projectId, UUID previousBaselineId, @NotNull UUID newBaselineId,
                                         @NotNull Integer newBaselineVersionNo, @NotNull UUID changedBy,
                                         @NotNull OffsetDateTime changedAt) {}
}
