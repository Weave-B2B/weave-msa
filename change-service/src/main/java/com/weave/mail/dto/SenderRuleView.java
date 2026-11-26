package com.weave.mail.dto;

import com.weave.mail.entity.MailSenderRule;
import java.time.OffsetDateTime;
import java.util.UUID;

public record SenderRuleView(UUID mailSenderRuleId, UUID projectId, String senderEmail, boolean enabled,
                             OffsetDateTime createdAt) {
    public static SenderRuleView from(MailSenderRule r) {
        return new SenderRuleView(r.getMailSenderRuleId(), r.getProjectId(), r.getSenderEmail(), r.getEnabled(),
                r.getCreatedAt());
    }
}
