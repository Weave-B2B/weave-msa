package com.weave.common.controller;

import com.weave.common.service.CommonService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * G. 공통 (인증·회사/구성원·감사·AI 분석 상태) — REST API 진입점 (API 명세서 G-xx)
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CommonController {

    private final CommonService commonService;
}
