package com.weave.common.dto;

import java.util.List;
import java.util.UUID;

public record AccountDepartureOptions(boolean passwordRequired, boolean googleReauthenticationAvailable,
        boolean canWithdraw, List<Membership> memberships) {
    public record Membership(UUID companyId, String companyName, UUID companyMemberId, String memberRole,
            boolean lastOwner, boolean canLeave, List<TransferTarget> transferTargets) { }
    public record TransferTarget(UUID companyMemberId, String memberName) { }
}
