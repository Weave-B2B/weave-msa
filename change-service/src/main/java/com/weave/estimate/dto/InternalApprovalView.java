package com.weave.estimate.dto;

import java.util.UUID;

public record InternalApprovalView(UUID internalApprovalId, UUID proposalVersionId, String status) {
    public boolean approved() {
        return "APPROVED".equals(status);
    }
}
