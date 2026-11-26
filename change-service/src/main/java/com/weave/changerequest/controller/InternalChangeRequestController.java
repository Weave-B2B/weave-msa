package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ChangeRequestCountsResponse;
import com.weave.changerequest.dto.CountResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/change-requests")
@RequiredArgsConstructor
public class InternalChangeRequestController {
    private final ChangeRequestFacade changeRequestFacade;

    @PostMapping("/counts")
    public Map<UUID, ChangeRequestCountsResponse> counts(@Valid @RequestBody ProjectIdsRequest request) {
        return changeRequestFacade.countChangeRequests(request.projectIds()).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> new ChangeRequestCountsResponse(
                        entry.getValue().openCount(), entry.getValue().totalCount())));
    }

    @GetMapping("/reanalysis-targets/count")
    public ResponseEntity<CountResponse> reanalysisCount(@RequestParam @NotNull UUID baselineId) {
        return ResponseEntity.ok(new CountResponse(changeRequestFacade.countReanalysisTargets(baselineId)));
    }

    public record ProjectIdsRequest(@NotNull List<@NotNull UUID> projectIds) {
    }
}
