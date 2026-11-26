package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.RateCardImportDtos.ConfirmRequest;
import com.weave.project.dto.RateCardImportDtos.ConfirmResponse;
import com.weave.project.dto.RateCardImportDtos.PreviewRequest;
import com.weave.project.dto.RateCardImportDtos.PreviewResponse;
import com.weave.project.service.RateCardImportService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 업로드된 일정·공수 엑셀(IMPACT_WORKBOOK) 문서 버전에서 단가표 미리보기 및 공식 등록.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/rate-card-imports")
@RequiredArgsConstructor
public class RateCardImportController {

    private final RateCardImportService rateCardImportService;

    @PostMapping("/preview")
    public PreviewResponse preview(
            @PathVariable UUID projectId,
            CurrentMember member,
            @Valid @RequestBody PreviewRequest request
    ) {
        return rateCardImportService.preview(projectId, member, request);
    }

    @PostMapping("/confirm")
    public ConfirmResponse confirm(
            @PathVariable UUID projectId,
            CurrentMember member,
            @Valid @RequestBody ConfirmRequest request
    ) {
        return rateCardImportService.confirm(projectId, member, request);
    }
}
