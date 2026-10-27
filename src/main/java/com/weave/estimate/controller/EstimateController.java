package com.weave.estimate.controller;

import com.weave.estimate.service.EstimateService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D. 영향 파악 및 내부 의사결정 — REST API 진입점 (API 명세서 D-xx)
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class EstimateController {

    private final EstimateService estimateService;
}
