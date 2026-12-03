package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.service.ProjectRateCardDirectService;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/rate-card-imports/direct")
@RequiredArgsConstructor
public class ProjectRateCardDirectController {
    private final ProjectRateCardDirectService service;
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProjectRateCardDirectService.Preview preview(@PathVariable UUID projectId, CurrentMember member,
            @RequestPart("file") MultipartFile file) throws IOException { return service.preview(projectId, member, file.getBytes()); }
    @PostMapping(value = "/confirm", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProjectRateCardDirectService.Result confirm(@PathVariable UUID projectId, CurrentMember member,
            @RequestPart("file") MultipartFile file, @RequestParam String sourceSha256, @RequestParam String normalizedInputHash,
            @RequestParam(required = false) UUID expectedCurrentVersionId, @RequestParam(required = false) UUID expectedCompanyVersionId,
            @RequestParam String operationId,
            @RequestParam(defaultValue = "false") boolean confirmZeroRates) throws IOException {
        return service.confirm(projectId, member, file.getBytes(), sourceSha256, normalizedInputHash, expectedCurrentVersionId, expectedCompanyVersionId, operationId, confirmZeroRates);
    }
}
