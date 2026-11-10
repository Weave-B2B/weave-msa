package com.weave.common.dto;

import java.util.UUID;

/** Display data for a company member, including inactive historical actors. */
public record MemberSummary(UUID companyMemberId, String memberName, String memberEmail) {
}
