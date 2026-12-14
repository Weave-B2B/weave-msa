package com.weave.agreement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public final class ProposalMailAttachmentDtos {
    private ProposalMailAttachmentDtos() {}

    public record QuotationRef(@NotNull UUID proposalId, @NotBlank String contentHash, @NotNull UUID approvalId) {}
    public record AttachmentView(boolean required, QuotationRef quotation, String fileName, String blockedReason) {}
}
