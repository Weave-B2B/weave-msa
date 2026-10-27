package com.weave.agreement.controller;

import com.weave.agreement.service.AgreementService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * E. 고객 협의 및 최종 합의 — REST API 진입점 (API 명세서 E-xx)
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AgreementController {

    private final AgreementService agreementService;
}
