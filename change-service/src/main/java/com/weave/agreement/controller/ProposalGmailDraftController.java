package com.weave.agreement.controller;

import com.weave.agreement.service.ProposalGmailDraftService;
import com.weave.global.auth.CurrentMember;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/agreements/proposals/{proposalId}/gmail-drafts")
@RequiredArgsConstructor
public class ProposalGmailDraftController {
    private final ProposalGmailDraftService drafts;

    public record DraftRequest(@NotBlank String expectedContentHash, @NotNull UUID approvalId,
            @NotBlank @Email @Size(max = 320) @Pattern(regexp = "[^\\r\\n,;<>]*") String to,
            @NotBlank @Size(max = 300) @Pattern(regexp = "[^\\r\\n]*") String subject,
            @NotBlank @Size(max = 20000) String body) {}
    public record DraftResponse(String draftId) {}

    @PostMapping
    public DraftResponse create(CurrentMember member, @PathVariable UUID proposalId, @Valid @RequestBody DraftRequest request) {
        return new DraftResponse(drafts.create(member, proposalId, request.expectedContentHash(), request.approvalId(),
                request.to(), request.subject(), request.body()));
    }
}
