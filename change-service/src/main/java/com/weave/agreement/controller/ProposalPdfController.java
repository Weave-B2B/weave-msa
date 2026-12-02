package com.weave.agreement.controller;

import com.weave.agreement.service.ProposalPdfService;
import com.weave.agreement.service.ProposalPdfService.DocumentKind;
import com.weave.global.auth.CurrentMember;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/agreements/proposals/{proposalId}/pdf")
@RequiredArgsConstructor
public class ProposalPdfController {
    private final ProposalPdfService documents;

    @GetMapping("/{kind}")
    public ResponseEntity<byte[]> pdf(CurrentMember member, @PathVariable UUID proposalId,
            @PathVariable DocumentKind kind, @RequestParam String expectedContentHash,
            @RequestParam(required = false) UUID approvalId, @RequestParam(defaultValue = "false") boolean download) {
        var pdf = documents.generate(member, proposalId, kind, expectedContentHash, approvalId, download);
        var disposition = download ? ContentDisposition.attachment() : ContentDisposition.inline();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.filename(pdf.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff").body(pdf.bytes());
    }
}

