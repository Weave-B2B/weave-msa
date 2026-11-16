package com.weave.project.controller;

import com.weave.global.exception.BusinessException;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * AI Server 전용 내부 API — Agent3(공수 산정)가 단가표(Rate Card)를 조회한다.
 * 서비스 토큰(X-Internal-Token)으로 인증한다(/internal/** 인터셉터).
 */
@RestController
@RequestMapping("/internal/v1")
@RequiredArgsConstructor
public class InternalRateCardController {

    private final ProjectFacade projectFacade;
    private final RateCardVersionRepository rateCardVersionRepository;
    private final RoleRateRepository roleRateRepository;

    @GetMapping("/projects/{projectId}/rate-card")
    public RateCardResponse currentRateCard(@PathVariable UUID projectId) {
        return projectFacade.findCurrentRateCard(projectId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.RATE_CARD_NOT_FOUND,
                        "프로젝트의 유효한 단가표를 찾을 수 없습니다: " + projectId));
    }

    @GetMapping("/rate-cards/{rateCardId}")
    public RateCardResponse rateCardById(@PathVariable UUID rateCardId) {
        return rateCardVersionRepository.findById(rateCardId)
                .map(v -> RateCardResponse.of(v, roleRateRepository.findWithJobRoleByRateCardVersion(v)))
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.RATE_CARD_NOT_FOUND,
                        "단가표를 찾을 수 없습니다: " + rateCardId));
    }
}
