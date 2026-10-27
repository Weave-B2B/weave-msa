package com.weave.scope.controller;

import com.weave.scope.service.ScopeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * C. 합의 근거 검색 및 범위 판단 — REST API 진입점 (API 명세서 C-xx)
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ScopeController {

    private final ScopeService scopeService;
}
