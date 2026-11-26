package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.CurrentRateCardResponse;
import com.weave.project.dto.RateCardCreateRequest;
import com.weave.project.dto.RateCardCreateResponse;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardSummaryResponse;
import com.weave.project.service.RateCardService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * A. 단가표 (A-30 ~ A-33)
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/rate-cards")
@RequiredArgsConstructor
public class RateCardController {

    private final RateCardService rateCardService;

    /** A-33 새 단가표 버전 등록 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RateCardCreateResponse create(@PathVariable UUID projectId, CurrentMember member,
                                         @Valid @RequestBody RateCardCreateRequest request) {
        return rateCardService.create(projectId, member, request);
    }

    /** A-30 현재 단가표 */
    @GetMapping("/current")
    public CurrentRateCardResponse getCurrent(@PathVariable UUID projectId, CurrentMember member) {
        return rateCardService.getCurrent(projectId, member);
    }

    /** A-31 단가표 버전 목록 */
    @GetMapping
    public PageResponse<RateCardSummaryResponse> list(@PathVariable UUID projectId, CurrentMember member,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return rateCardService.list(projectId, member, page, size);
    }

    /** A-32 단가표 상세 */
    @GetMapping("/{rateCardVersionId}")
    public RateCardResponse get(@PathVariable UUID projectId, @PathVariable UUID rateCardVersionId,
                                CurrentMember member) {
        return rateCardService.get(projectId, rateCardVersionId, member);
    }
}
