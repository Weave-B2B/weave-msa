package com.weave.changerequest.controller;

import com.weave.changerequest.service.ChangeRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * B. 변경 요청 접수 및 구조화 — REST API 진입점 (API 명세서 B-xx)
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ChangeRequestController {

    private final ChangeRequestService changeRequestService;
}
