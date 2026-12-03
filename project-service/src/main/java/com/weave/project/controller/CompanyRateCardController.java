package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.service.CompanyRateCardService;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/company")
@RequiredArgsConstructor
public class CompanyRateCardController {
    private final CompanyRateCardService service;

    @PostMapping(value = "/rate-card-imports/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CompanyRateCardService.Preview preview(CurrentMember member, @RequestPart("file") MultipartFile file) throws IOException {
        return service.preview(member, file.getBytes());
    }

    @PostMapping(value = "/rate-card-imports/confirm", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CompanyRateCardService.Registered confirm(CurrentMember member, @RequestPart("file") MultipartFile file,
            @RequestParam String sourceSha256, @RequestParam String normalizedInputHash,
            @RequestParam(required = false) UUID expectedCurrentVersionId, @RequestParam String operationId,
            @RequestParam(defaultValue = "false") boolean confirmZeroRates) throws IOException {
        return service.confirm(member, file.getBytes(), sourceSha256, normalizedInputHash, expectedCurrentVersionId, operationId, confirmZeroRates);
    }

    @GetMapping("/rate-cards/current")
    public CompanyRateCardService.Current current(CurrentMember member) { return service.current(member); }
}
