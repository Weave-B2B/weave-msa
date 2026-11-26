package com.weave.project.controller;

import com.weave.project.service.ImpactWorkbookService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 기존 내부 서비스 토큰 인증을 사용한다. 스프레드시트 원본은 AI의 지정된 S3 버킷에서 읽는다. */
@RestController
@RequestMapping("/internal/v1/projects")
@RequiredArgsConstructor
public class InternalImpactWorkbookController {
    private final ImpactWorkbookService service;
    @GetMapping("/{projectId}/impact-workbook")
    public ImpactWorkbookService.Current current(@PathVariable UUID projectId) { return service.current(projectId); }
}
